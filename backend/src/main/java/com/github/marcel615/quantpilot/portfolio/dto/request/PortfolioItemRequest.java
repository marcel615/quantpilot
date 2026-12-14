package com.github.marcel615.quantpilot.portfolio.dto.request;

import java.math.BigDecimal;

/** A plan item sets {@code targetWeightPercent}; an actual item sets {@code quantity} and {@code averagePrice}. */
public record PortfolioItemRequest(
    String symbol,
    BigDecimal targetWeightPercent,
    BigDecimal quantity,
    BigDecimal averagePrice
) {}
