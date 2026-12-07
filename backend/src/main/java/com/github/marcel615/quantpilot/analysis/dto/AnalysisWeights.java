package com.github.marcel615.quantpilot.analysis.dto;

import java.math.BigDecimal;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record AnalysisWeights(
    String mode,
    BigDecimal minimumWeightPercent,
    List<Allocation> allocations
) {
    public record Allocation(
        String symbol,
        BigDecimal weightPercent
    ) {}
}
