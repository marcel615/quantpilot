package com.github.marcel615.quantpilot.auth.repository;

import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {
    boolean existsByEmail(String email);

    Optional<User> findByEmail(String email);

    /**
     * Reads the account and locks its row until the transaction ends, so the changes of one account (nickname,
     * password, withdrawal) run one after another and see each other's result.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);
}
