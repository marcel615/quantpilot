package com.github.marcel615.quantpilot.auth.dto.response;

public record VerificationTokenResponse(
    String verificationToken,
    long expiresInSeconds
) {
    @Override
    public String toString() {
        return "VerificationTokenResponse[expiresInSeconds=" + expiresInSeconds + "]";
    }
}
