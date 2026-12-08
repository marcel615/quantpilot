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
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.config.AuthProperties;
import com.github.marcel615.quantpilot.auth.dto.request.SignUpRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeConfirmRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeRequest;
import com.github.marcel615.quantpilot.auth.dto.response.SignUpResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.entity.SignupVerification;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.SignupVerificationRepository;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.MailException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Email-verified registration: issue a code, confirm it for a one-time token, then register with that token.
 *
 * <p>Each step runs in its own transaction that first takes a per-email advisory lock, so concurrent requests for one
 * email see each other's writes. The mail is sent after the issuing transaction commits so that no database
 * transaction waits on the SMTP server; a delivery failure deletes the issued code again.
 */
@Slf4j
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class SignUpService {
    private static final int CODE_DIGITS = 6;
    private static final int TOKEN_BYTES = 32;
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    private static final Duration RETENTION = Duration.ofDays(1);

    private final UserRepository users;
    private final SignupVerificationRepository verifications;
    private final PasswordEncoder passwordEncoder;
    private final SignupMailSender mailSender;
    private final AuthProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final AttemptLimiter limiter;
    private final SecureRandom random = new SecureRandom();

    /** Issues a code; besides the per-email limits, one client address may ask for a limited number of codes per hour. */
    public VerificationCodeResponse requestCode(VerificationCodeRequest request, String clientIp) {
        long sentFromAddress = limiter.record(AttemptLimiter.SIGNUP_CODES_BY_IP + clientIp, SEND_WINDOW);
        if (sentFromAddress > properties.ipHourlySendLimit()) {
            throw new BusinessException(ErrorCode.CODE_SEND_LIMIT_EXCEEDED);
        }
        String email = normalize(request.email());
        String code = randomCode();
        UUID issuedId = transactions.execute(status -> issue(email, code));

        try {
            mailSender.sendCode(email, code, properties.codeTtl());
        } catch (MailException exception) {
            discard(issuedId);
            throw new BusinessException(ErrorCode.EMAIL_DELIVERY_FAILED, exception);
        }
        return new VerificationCodeResponse(
            properties.codeTtl().toSeconds(), properties.resendInterval().toSeconds());
    }

    public VerificationTokenResponse confirmCode(VerificationCodeConfirmRequest request) {
        String email = normalize(request.email());
        String token = randomToken();
        // A wrong code must still persist its failed attempt, so the failure is raised after the commit.
        ErrorCode failure = transactions.execute(status -> confirm(email, request.code(), token));
        if (failure != null) {
            throw new BusinessException(failure);
        }
        return new VerificationTokenResponse(token, properties.tokenTtl().toSeconds());
    }

    public SignUpResponse signUp(SignUpRequest request) {
        String email = normalize(request.email());
        try {
            User user = transactions.execute(status -> register(email, request));
            return SignUpResponse.from(user);
        } catch (DataIntegrityViolationException exception) {
            // The unique email constraint is the last guard against a concurrent registration; any other violation is a bug.
            if (isDuplicateEmail(exception)) {
                throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED, exception);
            }
            throw exception;
        }
    }

    private static boolean isDuplicateEmail(DataIntegrityViolationException exception) {
        String detail = exception.getMostSpecificCause().getMessage();
        return detail != null && detail.contains("uq_users_email");
    }

    private UUID issue(String email, String code) {
        Instant now = clock.instant();
        verifications.lockEmail(email);
        if (users.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        Optional<SignupVerification> latest = verifications.findFirstByEmailOrderByCreatedAtDesc(email);
        if (latest.isPresent() && now.isBefore(latest.get().getCreatedAt().plus(properties.resendInterval()))) {
            throw new BusinessException(ErrorCode.CODE_RESEND_TOO_SOON);
        }
        if (verifications.countByEmailAndCreatedAtAfter(email, now.minus(SEND_WINDOW)) >= properties.hourlySendLimit()) {
            throw new BusinessException(ErrorCode.CODE_SEND_LIMIT_EXCEEDED);
        }
        verifications.deleteOlderThan(email, now.minus(RETENTION));
        SignupVerification issued = new SignupVerification(email, passwordEncoder.encode(code), now, properties.codeTtl());
        return verifications.save(issued).getId();
    }

    private ErrorCode confirm(String email, String code, String token) {
        Instant now = clock.instant();
        verifications.lockEmail(email);
        SignupVerification latest = verifications.findFirstByEmailOrderByCreatedAtDesc(email).orElse(null);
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

    private User register(String email, SignUpRequest request) {
        Instant now = clock.instant();
        verifications.lockEmail(email);
        SignupVerification verification = verifications.findByEmailAndTokenHash(email, sha256(request.verificationToken()))
            .filter(found -> found.isTokenUsable(now))
            .orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_REQUIRED));
        if (users.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        verification.consume(now);
        User user = users.saveAndFlush(new User(email, request.nickname(), passwordEncoder.encode(request.password()), now));
        // The verification rows only exist to authorize this registration.
        verifications.deleteAllByEmail(email);
        return user;
    }

    private void discard(UUID issuedId) {
        try {
            transactions.executeWithoutResult(status -> verifications.deleteById(issuedId));
        } catch (RuntimeException exception) {
            // The resend interval still throttles the user; the row is purged with later issues.
            log.warn("Could not discard the verification code of a failed delivery", exception);
        }
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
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
}
