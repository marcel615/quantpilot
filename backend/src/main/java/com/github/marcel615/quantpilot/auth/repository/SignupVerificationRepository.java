package com.github.marcel615.quantpilot.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.SignupVerification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SignupVerificationRepository extends JpaRepository<SignupVerification, UUID> {
    Optional<SignupVerification> findFirstByEmailOrderByCreatedAtDesc(String email);

    Optional<SignupVerification> findByEmailAndTokenHash(String email, String tokenHash);

    long countByEmailAndCreatedAtAfter(String email, Instant after);

    @Modifying
    @Query("delete from SignupVerification v where v.email = :email")
    void deleteAllByEmail(@Param("email") String email);

    @Modifying
    @Query("delete from SignupVerification v where v.email = :email and v.createdAt < :before")
    void deleteOlderThan(@Param("email") String email, @Param("before") Instant before);

    /**
     * Serializes the issue, confirm and registration steps of one email until the surrounding transaction ends, so
     * concurrent requests cannot both pass a check before either writes.
     */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtext(:email))) as locked", nativeQuery = true)
    int lockEmail(@Param("email") String email);
}
