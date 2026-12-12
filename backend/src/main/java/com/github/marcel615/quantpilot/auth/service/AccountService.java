package com.github.marcel615.quantpilot.auth.service;

import java.util.List;
import java.util.Optional;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.auth.dto.request.ChangePasswordRequest;
import com.github.marcel615.quantpilot.auth.dto.request.WithdrawalRequest;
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
 * session cannot be used to guess the password. The password change and the withdrawal share that count.
 *
 * <p>Every change reads the account with a row lock, so changes of one account run one after another: a change that
 * waited for a withdrawal finds no account instead of writing to a deleted row, and a withdrawal that waited for a
 * password change checks the new password.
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
    private final EmailVerificationService verification;

    /** @return the updated account, or empty when the account of the session no longer exists */
    public Optional<User> changeNickname(AuthenticatedUser principal, String nickname) {
        return Optional.ofNullable(transactions.execute(status -> users.findByIdForUpdate(principal.id()).map(user -> {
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
        String key = currentPasswordFailures(principal);
        if (limiter.record(key, properties.failureWindow()) > properties.maxFailuresPerEmail()) {
            throw new BusinessException(ErrorCode.PASSWORD_CHANGE_TOO_MANY_ATTEMPTS);
        }
        Boolean changed = transactions.execute(status -> {
            Optional<User> found = users.findByIdForUpdate(principal.id());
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

    /**
     * Deletes the account and every personal record of it after the current password is confirmed. Nothing of the
     * account is kept, so the email can sign up again at once. The caller ends the login sessions after this returns,
     * that is after the deletion is committed.
     *
     * <p>A table that stores data of a user references {@code users(id)} with {@code ON DELETE CASCADE}, so the same
     * delete removes it; data kept elsewhere (Redis, files) must be removed here.
     *
     * @return {@code false} when the account of the session no longer exists, e.g. after a withdrawal on another
     *     device
     * @throws BusinessException {@link ErrorCode#ACCOUNT_MISMATCH} when the request names another account than the
     *     session's
     */
    public boolean withdraw(AuthenticatedUser principal, WithdrawalRequest request) {
        // Checked before anything is counted or deleted: the account on screen is not the one of the session.
        if (!principal.id().equals(request.userId())) {
            throw new BusinessException(ErrorCode.ACCOUNT_MISMATCH);
        }
        String key = currentPasswordFailures(principal);
        if (limiter.record(key, properties.failureWindow()) > properties.maxFailuresPerEmail()) {
            throw new BusinessException(ErrorCode.WITHDRAWAL_TOO_MANY_ATTEMPTS);
        }
        Boolean deleted = transactions.execute(status -> {
            // Locked before the account is read: a password reset of the email that is running commits first, so the
            // check below sees its new password, and a second withdrawal finds no account and deletes nothing. The
            // email of the session is the account's, because an email never changes.
            verification.lockForAccountDeletion(principal.email());
            Optional<User> found = users.findByIdForUpdate(principal.id());
            if (found.isEmpty()) {
                return false;
            }
            User user = found.get();
            if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
                throw new BusinessException(ErrorCode.CURRENT_PASSWORD_INVALID);
            }
            verification.forget(user.getEmail());
            users.delete(user);
            return true;
        });
        if (!Boolean.TRUE.equals(deleted)) {
            return false;
        }
        // The counters would otherwise still limit a new account of the same email for the rest of their window.
        limiter.clear(key);
        limiter.clear(AttemptLimiter.LOGIN_FAILURES_BY_EMAIL + principal.email());
        return true;
    }

    private static String currentPasswordFailures(AuthenticatedUser principal) {
        return AttemptLimiter.CURRENT_PASSWORD_FAILURES_BY_USER + principal.getName();
    }
}
