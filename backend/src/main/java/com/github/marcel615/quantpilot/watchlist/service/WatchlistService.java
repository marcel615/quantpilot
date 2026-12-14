package com.github.marcel615.quantpilot.watchlist.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.github.marcel615.quantpilot.auth.service.AccountGuard;
import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.market.Instrument;
import com.github.marcel615.quantpilot.market.service.MarketCatalog;
import com.github.marcel615.quantpilot.watchlist.dto.response.WatchlistItemResponse;
import com.github.marcel615.quantpilot.watchlist.entity.WatchlistItem;
import com.github.marcel615.quantpilot.watchlist.repository.WatchlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The instruments a user follows. The owner is always the user of the session. */
@Service
@Profile("postgres")
@RequiredArgsConstructor
public class WatchlistService {
    static final int MAX_ITEMS = 100;

    private final WatchlistRepository items;
    private final MarketCatalog catalog;
    private final AccountGuard accounts;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<WatchlistItemResponse> list(AuthenticatedUser principal) {
        accounts.require(principal);
        Map<String, Instrument> instruments = catalog.instruments();
        return items.findByUserIdOrderByCreatedAtDescSymbolAsc(principal.id()).stream()
            .filter(item -> instruments.containsKey(item.getSymbol()))
            .map(item -> WatchlistItemResponse.of(instruments.get(item.getSymbol()), item.getCreatedAt()))
            .toList();
    }

    @Transactional
    public WatchlistItemResponse add(AuthenticatedUser principal, String symbol) {
        // A session whose account is gone is answered first, before anything else about the request is judged.
        accounts.require(principal);
        Instrument instrument = catalog.instruments().get(symbol);
        if (instrument == null) {
            throw new BusinessException(ErrorCode.INSTRUMENT_NOT_FOUND);
        }
        accounts.lock(principal);
        if (items.existsByUserIdAndSymbol(principal.id(), symbol)) {
            throw new BusinessException(ErrorCode.WATCHLIST_ALREADY_REGISTERED);
        }
        if (items.countByUserId(principal.id()) >= MAX_ITEMS) {
            throw new BusinessException(ErrorCode.WATCHLIST_LIMIT_EXCEEDED);
        }
        Instant now = clock.instant();
        items.save(new WatchlistItem(principal.id(), symbol, now));
        return WatchlistItemResponse.of(instrument, now);
    }

    /** Removing an instrument that is not followed is not an error, so repeating a request or a second tab is safe. */
    @Transactional
    public void remove(AuthenticatedUser principal, String symbol) {
        accounts.lock(principal);
        items.deleteByUserIdAndSymbol(principal.id(), symbol);
    }
}
