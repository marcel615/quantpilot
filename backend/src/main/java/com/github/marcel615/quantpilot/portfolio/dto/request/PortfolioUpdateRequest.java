package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.util.List;

/**
 * The kind of a portfolio never changes, so an update carries only the name and the whole new item list. The optional
 * {@code reason} (TRADE, REBALANCING or CORRECTION for actual holdings) and {@code memo} describe the change in the
 * history of the portfolio.
 */
public record PortfolioUpdateRequest(
    String name,
    List<PortfolioItemRequest> items,
    String reason,
    String memo
) {}
