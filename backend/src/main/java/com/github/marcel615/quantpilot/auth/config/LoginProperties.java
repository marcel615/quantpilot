package com.github.marcel615.quantpilot.auth.config;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Login session and login failure policy. The defaults are the policy of {@code specs/auth-policy.md}. */
@Validated
@ConfigurationProperties("quantpilot.auth.login")
public record LoginProperties(
    @DefaultValue("30m") @NotNull Duration sessionTimeout,
    @DefaultValue("14d") @NotNull Duration rememberMeDuration,
    @DefaultValue("15m") @NotNull Duration failureWindow,
    @DefaultValue("5") @Min(1) int maxFailuresPerEmail,
    @DefaultValue("30") @Min(1) int maxFailuresPerIp,
    @DefaultValue("false") boolean secureCookies
) {}
