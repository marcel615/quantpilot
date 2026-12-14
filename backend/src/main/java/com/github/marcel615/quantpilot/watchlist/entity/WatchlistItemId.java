package com.github.marcel615.quantpilot.watchlist.entity;

import java.io.Serializable;
import java.util.UUID;

public record WatchlistItemId(UUID userId, String symbol) implements Serializable {
}
