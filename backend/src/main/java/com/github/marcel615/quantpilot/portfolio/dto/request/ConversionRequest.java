package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.util.List;

/** The real quantity and average price of every symbol of the plan, and an optional name for the new portfolio. */
public record ConversionRequest(
    String name,
    List<PortfolioItemRequest> holdings
) {}
