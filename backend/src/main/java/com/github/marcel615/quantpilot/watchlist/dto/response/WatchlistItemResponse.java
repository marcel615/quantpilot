package com.github.marcel615.quantpilot.watchlist.dto.response;

import java.time.Instant;

import com.github.marcel615.quantpilot.market.Instrument;

public record WatchlistItemResponse(
    String symbol,
    String name,
    String type,
    String exchange,
    String sector,
    String classification,
    String tradingViewSymbol,
    Instant addedAt
) {
    public static WatchlistItemResponse of(Instrument instrument, Instant addedAt) {
        return new WatchlistItemResponse(instrument.symbol(), instrument.name(), instrument.type(),
            instrument.exchange(), instrument.sector(), instrument.classification(), instrument.tradingViewSymbol(),
            addedAt);
    }
}
