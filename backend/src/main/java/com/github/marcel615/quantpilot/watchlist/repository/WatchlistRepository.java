package com.github.marcel615.quantpilot.watchlist.repository;

import java.util.List;
import java.util.UUID;

import com.github.marcel615.quantpilot.watchlist.entity.WatchlistItem;
import com.github.marcel615.quantpilot.watchlist.entity.WatchlistItemId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WatchlistRepository extends JpaRepository<WatchlistItem, WatchlistItemId> {
    /** Newest first; the symbol breaks ties so the order is stable. */
    List<WatchlistItem> findByUserIdOrderByCreatedAtDescSymbolAsc(UUID userId);

    long countByUserId(UUID userId);

    boolean existsByUserIdAndSymbol(UUID userId, String symbol);

    @Modifying
    @Query("delete from WatchlistItem i where i.userId = :userId and i.symbol = :symbol")
    void deleteByUserIdAndSymbol(@Param("userId") UUID userId, @Param("symbol") String symbol);
}
