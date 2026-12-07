package com.github.marcel615.quantpilot.auth.config;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class AuthConfig {
    /** Overridden by tests to move time without sleeping. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Hashes passwords and verification codes with a per-hash salt. Spring Security itself arrives with QP-33. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
