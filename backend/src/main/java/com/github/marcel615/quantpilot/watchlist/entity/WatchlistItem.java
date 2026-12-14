package com.github.marcel615.quantpilot.watchlist.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** One instrument a user follows; the user id references {@code users(id)} with {@code ON DELETE CASCADE}. */
@Getter
@Entity
@Table(name = "watchlist_items")
@IdClass(WatchlistItemId.class)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WatchlistItem {
    @Id
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Id
    @Column(nullable = false, updatable = false)
    private String symbol;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public WatchlistItem(UUID userId, String symbol, Instant createdAt) {
        this.userId = userId;
        this.symbol = symbol;
        this.createdAt = createdAt;
    }
}
