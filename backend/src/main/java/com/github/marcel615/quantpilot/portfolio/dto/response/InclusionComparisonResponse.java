package com.github.marcel615.quantpilot.portfolio.dto.response;

import java.math.BigDecimal;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;

/** The comparison of the whole account before and after adding the candidates, with the holdings it started from. */
public record InclusionComparisonResponse(
    Holdings holdings,
    PortfolioComparisonResponse comparison
) {
    /** The consolidated actual holdings at {@code asOf}: their current weights became the base portfolio. */
    public record Holdings(
        String asOf,
        BigDecimal marketValue,
        List<Allocation> allocations
    ) {}
}
