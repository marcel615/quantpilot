package com.github.marcel615.quantpilot.auth.dto.response;

public record VerificationCodeResponse(
    long expiresInSeconds,
    long resendAvailableInSeconds
) {}
