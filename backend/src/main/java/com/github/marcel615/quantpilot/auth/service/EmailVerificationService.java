package com.github.marcel615.quantpilot.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.config.AuthProperties;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.entity.EmailVerification;
import com.github.marcel615.quantpilot.auth.entity.VerificationPurpose;
import com.github.marcel615.quantpilot.auth.repository.EmailVerificationRepository;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.MailException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proves the ownership of an email: issue a code, confirm it for a one-time token, then spend that token on the
 * action the code was issued for (a signup or a password reset). The steps and limits are the same for every purpose,
 * and the codes of different purposes do not affect each other.
 *
 * <p>Each step runs in its own transaction that first takes a per-email advisory lock, so concurrent requests for one
 * email see each other's writes. The mail is sent after the issuing transaction commits so that no database
 * transaction waits on the SMTP server; a delivery failure deletes the issued code again.
 *
 * <p>A password reset must not tell whether the email has an account: its code is issued and limited for every
 * email, and only an email with an account receives the mail. A signup answers that the email is registered
 * instead, because the user has to know.
 */
@Slf4j
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class EmailVerificationService {
    private static final int CODE_DIGITS = 6;
    private static final int TOKEN_BYTES = 32;
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    private static final Duration RETENTION = Duration.ofDays(1);

    private final UserRepository users;
    private final EmailVerificationRepository verifications;
    private final PasswordEncoder passwordEncoder;
    private final VerificationMailSender mailSender;
    private final AuthProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final AttemptLimiter limiter;
    private final SecureRandom random = new SecureRandom();

    /**
     * Issues a code for the normalized email; besides the per-email limits, one client address may ask for a limited
     * number of codes per hour and purpose.
     */
    public VerificationCodeResponse requestCode(VerificationPurpose purpose, String email, String clientIp) {
        long sentFromAddress = limiter.record(ipCounter(purpose) + clientIp, SEND_WINDOW);
        if (sentFromAddress > properties.ipHourlySendLimit()) {
            throw new BusinessException(ErrorCode.CODE_SEND_LIMIT_EXCEEDED);
        }
        String code = randomCode();
        Issued issued = transactions.execute(status -> issue(purpose, email, code));

        if (issued.deliver()) {
            try {
                mailSender.sendCode(purpose, email, code, properties.codeTtl());
            } catch (MailException exception) {
                discard(issued.id());
                throw new BusinessException(ErrorCode.EMAIL_DELIVERY_FAILED, exception);
            }
        }
        return new VerificationCodeResponse(
            properties.codeTtl().toSeconds(), properties.resendInterval().toSeconds());
    }

    public VerificationTokenResponse confirmCode(VerificationPurpose purpose, String email, String code) {
        String token = randomToken();
        // A wrong code must still persist its failed attempt, so the failure is raised after the commit.
        ErrorCode failure = transactions.execute(status -> confirm(purpose, email, code, token));
        if (failure != null) {
            throw new BusinessException(failure);
        }
        return new VerificationTokenResponse(token, properties.tokenTtl().toSeconds());
    }

    /**
     * Spends the token of a confirmed code. Call it inside the transaction that performs the action, so that a
     * failure of the action leaves the token unspent.
     *
     * @throws BusinessException {@link ErrorCode#VERIFICATION_REQUIRED} when the token is unknown, expired or spent
     */
    public void consumeToken(VerificationPurpose purpose, String email, String token) {
        Instant now = clock.instant();
        verifications.lock(purpose.name(), email);
        EmailVerification verification = verifications
            .findByEmailAndPurposeAndTokenHash(email, purpose, sha256(token))
            .filter(found -> found.isTokenUsable(now))
            .orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_REQUIRED));
        verification.consume(now);
    }

    /** The verification rows only exist to authorize one action, so the action deletes them when it is done. */
    public void clear(VerificationPurpose purpose, String email) {
        verifications.deleteAllByEmailAndPurpose(email, purpose);
    }

    /**
     * Takes the password reset lock of the email until the transaction ends, for deleting its account. A reset of the
     * email that is running finishes first, and a reset that starts later waits and then finds the token deleted by
     * {@link #forget}. Take it before the account is read, so the deletion sees the result of a finished reset.
     *
     * <p>A signup needs no lock here, because no signup code is issued for an email while it has an account.
     */
    public void lockForAccountDeletion(String email) {
        verifications.lock(VerificationPurpose.PASSWORD_RESET.name(), email);
    }

    /**
     * Deletes every record of the email, of every purpose, when its account is deleted. Call it in the transaction
     * that deletes the account, after {@link #lockForAccountDeletion} and only once the account is known to exist, so
     * that a late request cannot delete the records of a new signup of the email.
     */
    public void forget(String email) {
        verifications.deleteAllByEmail(email);
    }

    private Issued issue(VerificationPurpose purpose, String email, String code) {
        Instant now = clock.instant();
        verifications.lock(purpose.name(), email);
        boolean registered = users.existsByEmail(email);
        if (purpose == VerificationPurpose.SIGNUP && registered) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        Optional<EmailVerification> latest =
            verifications.findFirstByEmailAndPurposeOrderByCreatedAtDesc(email, purpose);
        if (latest.isPresent() && now.isBefore(latest.get().getCreatedAt().plus(properties.resendInterval()))) {
            throw new BusinessException(ErrorCode.CODE_RESEND_TOO_SOON);
        }
        if (verifications.countByEmailAndPurposeAndCreatedAtAfter(email, purpose, now.minus(SEND_WINDOW))
            >= properties.hourlySendLimit()) {
            throw new BusinessException(ErrorCode.CODE_SEND_LIMIT_EXCEEDED);
        }
        verifications.deleteOlderThan(email, purpose, now.minus(RETENTION));
        EmailVerification issued =
            new EmailVerification(email, purpose, passwordEncoder.encode(code), now, properties.codeTtl());
        UUID id = verifications.save(issued).getId();
        // An email without an account keeps the issued record, so that it is limited like any other, but gets no mail.
        return new Issued(id, purpose == VerificationPurpose.SIGNUP || registered);
    }

    private ErrorCode confirm(VerificationPurpose purpose, String email, String code, String token) {
        Instant now = clock.instant();
        verifications.lock(purpose.name(), email);
        EmailVerification latest =
            verifications.findFirstByEmailAndPurposeOrderByCreatedAtDesc(email, purpose).orElse(null);
        if (latest == null || !latest.isCodeUsable(now)) {
            return ErrorCode.CODE_EXPIRED;
        }
        if (latest.hasExhaustedAttempts(properties.maxCodeAttempts())) {
            return ErrorCode.CODE_TOO_MANY_ATTEMPTS;
        }
        if (!passwordEncoder.matches(code, latest.getCodeHash())) {
            latest.recordFailedAttempt();
            return latest.hasExhaustedAttempts(properties.maxCodeAttempts())
                ? ErrorCode.CODE_TOO_MANY_ATTEMPTS
                : ErrorCode.CODE_INVALID;
        }
        latest.markVerified(sha256(token), now, properties.tokenTtl());
        return null;
    }

    private void discard(UUID issuedId) {
        try {
            transactions.executeWithoutResult(status -> verifications.deleteById(issuedId));
        } catch (RuntimeException exception) {
            // The resend interval still throttles the user; the row is purged with later issues.
            log.warn("Could not discard the verification code of a failed delivery", exception);
        }
    }

    private static String ipCounter(VerificationPurpose purpose) {
        return switch (purpose) {
            case SIGNUP -> AttemptLimiter.SIGNUP_CODES_BY_IP;
            case PASSWORD_RESET -> AttemptLimiter.PASSWORD_RESET_CODES_BY_IP;
        };
    }

    private String randomCode() {
        return String.format("%0" + CODE_DIGITS + "d", random.nextInt((int) Math.pow(10, CODE_DIGITS)));
    }

    private String randomToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", exception);
        }
    }

    private record Issued(UUID id, boolean deliver) {}
}
