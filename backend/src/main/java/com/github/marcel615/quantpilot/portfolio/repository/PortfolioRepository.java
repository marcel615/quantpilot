package com.github.marcel615.quantpilot.portfolio.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.portfolio.entity.Portfolio;
import com.github.marcel615.quantpilot.portfolio.entity.PortfolioKind;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PortfolioRepository extends JpaRepository<Portfolio, UUID> {
    /** Every portfolio of the user with its items in one query, oldest first with the id breaking ties. */
    @Query("select distinct p from Portfolio p left join fetch p.items where p.userId = :userId "
        + "order by p.createdAt, p.id")
    List<Portfolio> findAllWithItems(@Param("userId") UUID userId);

    @Query("select distinct p from Portfolio p left join fetch p.items "
        + "where p.userId = :userId and p.kind = :kind order by p.createdAt, p.id")
    List<Portfolio> findAllWithItems(@Param("userId") UUID userId, @Param("kind") PortfolioKind kind);

    /** Another user's id is as absent as an unknown one, so an id reveals nothing about other accounts. */
    @EntityGraph(attributePaths = "items")
    Optional<Portfolio> findByIdAndUserId(UUID id, UUID userId);

    long countByUserId(UUID userId);

    boolean existsByUserIdAndNameIgnoreCase(UUID userId, String name);

    boolean existsByUserIdAndNameIgnoreCaseAndIdNot(UUID userId, String name, UUID id);
}
