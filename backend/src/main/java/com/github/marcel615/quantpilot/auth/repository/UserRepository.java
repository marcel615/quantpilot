package com.github.marcel615.quantpilot.auth.repository;

import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, UUID> {
    boolean existsByEmail(String email);

    Optional<User> findByEmail(String email);
}
