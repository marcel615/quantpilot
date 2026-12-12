package com.github.marcel615.quantpilot.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.EmailVerification;
import com.github.marcel615.quantpilot.auth.entity.VerificationPurpose;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {
    Optional<EmailVerification> findFirstByEmailAndPurposeOrderByCreatedAtDesc(String email, VerificationPurpose purpose);

    Optional<EmailVerification> findByEmailAndPurposeAndTokenHash(String email, VerificationPurpose purpose,
        String tokenHash);

    long countByEmailAndPurposeAndCreatedAtAfter(String email, VerificationPurpose purpose, Instant after);

    @Modifying
    @Query("delete from EmailVerification v where v.email = :email and v.purpose = :purpose")
    void deleteAllByEmailAndPurpose(@Param("email") String email, @Param("purpose") VerificationPurpose purpose);

    /** Removes the records of every purpose, e.g. when the account of the email is deleted. */
    @Modifying
    @Query("delete from EmailVerification v where v.email = :email")
    void deleteAllByEmail(@Param("email") String email);

    @Modifying
    @Query("delete from EmailVerification v where v.email = :email and v.purpose = :purpose and v.createdAt < :before")
    void deleteOlderThan(@Param("email") String email, @Param("purpose") VerificationPurpose purpose,
        @Param("before") Instant before);

    /**
     * Serializes the issue, confirm and use steps of one email and purpose until the surrounding transaction ends, so
     * concurrent requests cannot both pass a check before either writes.
     */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtext(:purpose || ':' || :email))) as locked",
        nativeQuery = true)
    int lock(@Param("purpose") String purpose, @Param("email") String email);
}
