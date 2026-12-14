package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.util.List;

public record PortfolioRequest(
    String kind,
    String name,
    List<PortfolioItemRequest> items
) {}
