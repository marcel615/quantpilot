package com.github.marcel615.quantpilot.auth.service;

import java.util.List;
import java.util.Optional;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.auth.dto.request.ChangePasswordRequest;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes the account of the signed-in user. The account is always the one of the session, never one named in the
 * request, so a user can only change their own data.
 *
 * <p>A wrong current password is counted per account before it is checked, like a login failure, so that a stolen
 * session cannot be used to guess the password.
 */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class AccountService {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AttemptLimiter limiter;
    private final LoginProperties properties;
    private final TransactionTemplate transactions;

    /** @return the updated account, or empty when the account of the session no longer exists */
    public Optional<User> changeNickname(AuthenticatedUser principal, String nickname) {
        return Optional.ofNullable(transactions.execute(status -> users.findById(principal.id()).map(user -> {
            user.changeNickname(nickname);
            return user;
        }).orElse(null)));
    }

    /**
     * Replaces the password after the current one is confirmed.
     *
     * @return {@code false} when the account of the session no longer exists
     */
    public boolean changePassword(AuthenticatedUser principal, ChangePasswordRequest request) {
        String key = AttemptLimiter.PASSWORD_CHANGE_FAILURES_BY_USER + principal.getName();
        if (limiter.record(key, properties.failureWindow()) > properties.maxFailuresPerEmail()) {
            throw new BusinessException(ErrorCode.PASSWORD_CHANGE_TOO_MANY_ATTEMPTS);
        }
        Boolean changed = transactions.execute(status -> {
            Optional<User> found = users.findById(principal.id());
            if (found.isEmpty()) {
                return false;
            }
            User user = found.get();
            if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
                throw new BusinessException(ErrorCode.CURRENT_PASSWORD_INVALID);
            }
            limiter.clear(key);
            if (request.currentPassword().equals(request.newPassword())) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST,
                    List.of(new FieldError("newPassword", "새 비밀번호는 현재 비밀번호와 달라야 합니다.")));
            }
            user.changePasswordHash(passwordEncoder.encode(request.newPassword()));
            return true;
        });
        return Boolean.TRUE.equals(changed);
    }
}
