package com.github.marcel615.quantpilot.auth.service;

import java.time.Clock;
import java.time.Instant;

import com.github.marcel615.quantpilot.auth.dto.request.SignUpRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeConfirmRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeRequest;
import com.github.marcel615.quantpilot.auth.dto.response.SignUpResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.entity.VerificationPurpose;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Email-verified registration: the email code of {@link EmailVerificationService}, then the account. */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class SignUpService {
    private static final VerificationPurpose PURPOSE = VerificationPurpose.SIGNUP;

    private final UserRepository users;
    private final EmailVerificationService verification;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public VerificationCodeResponse requestCode(VerificationCodeRequest request, String clientIp) {
        return verification.requestCode(PURPOSE, EmailAddresses.normalize(request.email()), clientIp);
    }

    public VerificationTokenResponse confirmCode(VerificationCodeConfirmRequest request) {
        return verification.confirmCode(PURPOSE, EmailAddresses.normalize(request.email()), request.code());
    }

    public SignUpResponse signUp(SignUpRequest request) {
        String email = EmailAddresses.normalize(request.email());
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

    private User register(String email, SignUpRequest request) {
        Instant now = clock.instant();
        verification.consumeToken(PURPOSE, email, request.verificationToken());
        if (users.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        User user = users.saveAndFlush(new User(email, request.nickname(), passwordEncoder.encode(request.password()), now));
        verification.clear(PURPOSE, email);
        return user;
    }
}
