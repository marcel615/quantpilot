package com.github.marcel615.quantpilot.auth.service;

import com.github.marcel615.quantpilot.auth.dto.request.PasswordResetRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeConfirmRequest;
import com.github.marcel615.quantpilot.auth.dto.request.VerificationCodeRequest;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationCodeResponse;
import com.github.marcel615.quantpilot.auth.dto.response.VerificationTokenResponse;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.entity.VerificationPurpose;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sets a new password for someone who proved the ownership of the email with a code. A reset ends every login session
 * of the account, because whoever held the old password may be signed in, and it clears the failed-login counter of
 * the email so that the owner can sign in at once.
 */
@Service
@Profile("postgres")
// Login sessions exist only in the web application, where Spring Session provides the session store.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
public class PasswordResetService {
    private static final VerificationPurpose PURPOSE = VerificationPurpose.PASSWORD_RESET;

    private final UserRepository users;
    private final EmailVerificationService verification;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;
    private final AttemptLimiter limiter;
    private final TransactionTemplate transactions;

    public VerificationCodeResponse requestCode(VerificationCodeRequest request, String clientIp) {
        return verification.requestCode(PURPOSE, EmailAddresses.normalize(request.email()), clientIp);
    }

    public VerificationTokenResponse confirmCode(VerificationCodeConfirmRequest request) {
        return verification.confirmCode(PURPOSE, EmailAddresses.normalize(request.email()), request.code());
    }

    public void reset(PasswordResetRequest request) {
        String email = EmailAddresses.normalize(request.email());
        User user = transactions.execute(status -> {
            verification.consumeToken(PURPOSE, email, request.verificationToken());
            // An email without an account never gets a code that can be confirmed, so this is not reachable by a
            // real request; the token of an account that was deleted meanwhile is rejected like a spent one.
            User account = users.findByEmail(email)
                .orElseThrow(() -> new BusinessException(ErrorCode.VERIFICATION_REQUIRED));
            account.changePasswordHash(passwordEncoder.encode(request.newPassword()));
            verification.clear(PURPOSE, email);
            return account;
        });
        sessionService.endEvery(user.getId());
        limiter.clear(AttemptLimiter.LOGIN_FAILURES_BY_EMAIL + email);
    }
}
