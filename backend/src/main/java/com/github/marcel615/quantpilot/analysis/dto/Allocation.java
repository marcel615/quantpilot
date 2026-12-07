package com.github.marcel615.quantpilot.analysis.dto;

import java.math.BigDecimal;

public record Allocation(
    String symbol,
    BigDecimal weightPercent
) {}
