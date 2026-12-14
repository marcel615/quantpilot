package com.github.marcel615.quantpilot.portfolio.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** A plan or a real holding set of one user; the user id references {@code users(id)} with {@code ON DELETE CASCADE}. */
@Getter
@Entity
@Table(name = "portfolios")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Portfolio {
    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private PortfolioKind kind;

    @Column(nullable = false)
    private String name;

    /** For a plan: the actual portfolio it was converted into. */
    @Column(name = "converted_portfolio_id")
    private UUID convertedPortfolioId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @ElementCollection
    @CollectionTable(name = "portfolio_items", joinColumns = @JoinColumn(name = "portfolio_id"))
    @OrderColumn(name = "item_order")
    private List<PortfolioItem> items = new ArrayList<>();

    public Portfolio(UUID userId, PortfolioKind kind, String name, List<PortfolioItem> items, Instant now) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.kind = kind;
        this.name = name;
        this.items.addAll(items);
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void replace(String name, List<PortfolioItem> items, Instant now) {
        this.name = name;
        this.items.clear();
        this.items.addAll(items);
        this.updatedAt = now;
    }

    public void convertedTo(UUID actualPortfolioId, Instant now) {
        this.convertedPortfolioId = actualPortfolioId;
        this.updatedAt = now;
    }
}
