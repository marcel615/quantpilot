package com.github.marcel615.quantpilot.auth.service;

import java.time.Duration;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window attempt counters in Redis, shared by every backend instance.
 *
 * <p>A window starts with the first attempt and its counter disappears when the window ends.
 */
@Component
@Profile("postgres")
@RequiredArgsConstructor
public class AttemptLimiter {
    public static final String LOGIN_FAILURES_BY_EMAIL = "quantpilot:auth:login-failures:email:";
    public static final String LOGIN_FAILURES_BY_IP = "quantpilot:auth:login-failures:ip:";
    public static final String SIGNUP_CODES_BY_IP = "quantpilot:auth:signup-codes:ip:";
    public static final String PASSWORD_RESET_CODES_BY_IP = "quantpilot:auth:password-reset-codes:ip:";
    /**
     * Wrong current passwords of one account, counted together for every change that asks for it (password change and
     * withdrawal) so that switching between them gives no extra guesses. The key keeps its first name.
     */
    public static final String CURRENT_PASSWORD_FAILURES_BY_USER = "quantpilot:auth:password-change-failures:user:";

    // Incrementing and starting the expiry in one script never leaves a counter without an expiry.
    private static final RedisScript<Long> RECORD = RedisScript.of("""
        local count = redis.call('INCR', KEYS[1])
        if count == 1 then
          redis.call('PEXPIRE', KEYS[1], ARGV[1])
        end
        return count
        """, Long.class);

    // Gives back one attempt of a window that is still open; an ended window stays ended.
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
        if redis.call('EXISTS', KEYS[1]) == 1 then
          return redis.call('DECR', KEYS[1])
        end
        return 0
        """, Long.class);

    private final StringRedisTemplate redis;

    /** Counts one attempt and returns the number of attempts in the current window, this one included. */
    public long record(String key, Duration window) {
        Long count = redis.execute(RECORD, List.of(key), String.valueOf(window.toMillis()));
        if (count == null) {
            throw new IllegalStateException("Redis returned no attempt count");
        }
        return count;
    }

    /** Takes back one attempt counted by {@link #record}, e.g. when it turned out not to be a failure. */
    public void release(String key) {
        redis.execute(RELEASE, List.of(key));
    }

    public void clear(String key) {
        redis.delete(key);
    }
}
