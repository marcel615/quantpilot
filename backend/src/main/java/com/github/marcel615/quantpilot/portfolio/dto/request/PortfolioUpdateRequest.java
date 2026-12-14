package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.util.List;

/** The kind of a portfolio never changes, so an update carries only the name and the whole new item list. */
public record PortfolioUpdateRequest(
    String name,
    List<PortfolioItemRequest> items
) {}
