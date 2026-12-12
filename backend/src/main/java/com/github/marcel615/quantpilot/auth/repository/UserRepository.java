package com.github.marcel615.quantpilot.auth.repository;

import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {
    boolean existsByEmail(String email);

    Optional<User> findByEmail(String email);

    /** @return the number of deleted rows, 0 when the account was already deleted */
    @Modifying
    @Query("delete from User u where u.id = :id")
    int deleteAccount(@Param("id") UUID id);
}
