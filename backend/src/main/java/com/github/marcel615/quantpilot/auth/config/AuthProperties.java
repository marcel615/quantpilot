package com.github.marcel615.quantpilot.auth.config;

import java.time.Duration;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Signup verification policy. The defaults are the policy of {@code specs/auth-policy.md}. */
@Validated
@ConfigurationProperties("quantpilot.auth.signup")
public record AuthProperties(
    @DefaultValue("5m") @NotNull Duration codeTtl,
    @DefaultValue("5") @Min(1) int maxCodeAttempts,
    @DefaultValue("60s") @NotNull Duration resendInterval,
    @DefaultValue("5") @Min(1) int hourlySendLimit,
    @DefaultValue("20") @Min(1) int ipHourlySendLimit,
    @DefaultValue("10m") @NotNull Duration tokenTtl,
    @DefaultValue("no-reply@quantpilot.local") @NotBlank String mailFrom
) {}
