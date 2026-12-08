package com.github.marcel615.quantpilot.auth.entity;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * One issued email code and, once the code is confirmed, the one-time token that authorizes the signup or the
 * password reset it was issued for.
 */
@Getter
@Entity
@Table(name = "email_verifications")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerification {
    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private VerificationPurpose purpose;

    @Column(name = "code_hash", nullable = false, updatable = false)
    private String codeHash;

    @Column(name = "code_expires_at", nullable = false, updatable = false)
    private Instant codeExpiresAt;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "token_hash")
    private String tokenHash;

    @Column(name = "token_expires_at")
    private Instant tokenExpiresAt;

    @Column(name = "consumed_at")
    private Instant consumedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public EmailVerification(String email, VerificationPurpose purpose, String codeHash, Instant now,
        Duration codeTtl) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.purpose = purpose;
        this.codeHash = codeHash;
        this.codeExpiresAt = now.plus(codeTtl);
        this.createdAt = now;
    }

    /** A code that was already confirmed or expired can no longer be checked. */
    public boolean isCodeUsable(Instant now) {
        return tokenHash == null && now.isBefore(codeExpiresAt);
    }

    public boolean hasExhaustedAttempts(int maxAttempts) {
        return failedAttempts >= maxAttempts;
    }

    public void recordFailedAttempt() {
        failedAttempts++;
    }

    public void markVerified(String tokenHash, Instant now, Duration tokenTtl) {
        this.tokenHash = tokenHash;
        this.tokenExpiresAt = now.plus(tokenTtl);
    }

    public boolean isTokenUsable(Instant now) {
        return tokenHash != null && consumedAt == null && now.isBefore(tokenExpiresAt);
    }

    public void consume(Instant now) {
        this.consumedAt = now;
    }
}
