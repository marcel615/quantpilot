package com.github.marcel615.quantpilot.analysis.dto.request;

import java.math.BigDecimal;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BacktestRequest(
    @NotNull AnalysisPeriod period,
    @NotNull @Size(min = 1, max = 6) List<@NotNull @Valid Strategy> strategies
) {
    public record Strategy(
        @NotNull @Size(min = 1, max = 60) String name,
        @NotNull @Size(min = 1, max = 40) List<@NotNull Allocation> allocations,
        BigDecimal initialInvestment,
        BigDecimal monthlyContribution,
        String rebalance
    ) {}
}
