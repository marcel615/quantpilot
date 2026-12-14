package com.github.marcel615.quantpilot.analysis.dto.request;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Holdings of the actual portfolios of one user, with the sector of each symbol, to value at the latest close. */
public record HoldingsValuationRequest(
    List<Portfolio> portfolios,
    Map<String, String> sectors
) {
    public record Portfolio(
        String id,
        String name,
        List<Holding> holdings
    ) {}

    public record Holding(
        String symbol,
        BigDecimal quantity,
        BigDecimal averagePrice
    ) {}
}
