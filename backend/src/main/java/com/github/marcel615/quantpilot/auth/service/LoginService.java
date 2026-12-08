package com.github.marcel615.quantpilot.auth.service;

import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.auth.dto.request.LoginRequest;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Checks an email and password and limits repeated failures per email and per client address.
 *
 * <p>An unknown email and a wrong password fail alike, and an unknown email still runs one password hash comparison
 * so that the response time does not tell whether the account exists.
 */
@Service
@Profile("postgres")
public class LoginService {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AttemptLimiter limiter;
    private final LoginProperties properties;
    private final String unknownUserHash;

    public LoginService(UserRepository users, PasswordEncoder passwordEncoder, AttemptLimiter limiter,
        LoginProperties properties) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.limiter = limiter;
        this.properties = properties;
        this.unknownUserHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public AuthenticatedUser authenticate(LoginRequest request, String clientIp) {
        String email = EmailAddresses.normalize(request.email());
        String emailKey = AttemptLimiter.LOGIN_FAILURES_BY_EMAIL + email;
        String addressKey = AttemptLimiter.LOGIN_FAILURES_BY_IP + clientIp;
        // Each attempt is counted as a failure before the password is checked, so concurrent attempts cannot all pass
        // the limit while the slow hash comparison runs; a successful attempt gives its count back.
        long emailFailures = limiter.record(emailKey, properties.failureWindow());
        long addressFailures = limiter.record(addressKey, properties.failureWindow());
        if (emailFailures > properties.maxFailuresPerEmail() || addressFailures > properties.maxFailuresPerIp()) {
            throw new BusinessException(ErrorCode.LOGIN_TOO_MANY_ATTEMPTS);
        }

        Optional<User> user = users.findByEmail(email);
        String hash = user.map(User::getPasswordHash).orElse(unknownUserHash);
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !matches) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
        limiter.clear(emailKey);
        limiter.release(addressKey);
        return new AuthenticatedUser(user.get().getId(), email);
    }

    public Optional<User> findUser(AuthenticatedUser user) {
        return users.findById(user.id());
    }
}
