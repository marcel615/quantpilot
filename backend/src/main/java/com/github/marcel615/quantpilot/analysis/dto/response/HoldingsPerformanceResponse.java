package com.github.marcel615.quantpilot.analysis.dto.response;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.marcel615.quantpilot.analysis.dto.Allocation;

/**
 * The value of the actual holdings at the latest completed close: each portfolio and their consolidation by symbol.
 * With no actual portfolio it has no valuation date and no consolidation.
 */
public record HoldingsPerformanceResponse(
    String asOf,
    String currency,
    Consolidated consolidated,
    List<PortfolioPerformance> portfolios
) {
    public record Totals(
        BigDecimal cost,
        BigDecimal pricedCost,
        BigDecimal marketValue,
        BigDecimal unrealizedPnl,
        BigDecimal returnPercent
    ) {}

    public record Holding(
        String symbol,
        String sector,
        BigDecimal quantity,
        BigDecimal averagePrice,
        BigDecimal cost,
        BigDecimal price,
        String priceDate,
        Boolean stalePrice,
        BigDecimal marketValue,
        BigDecimal unrealizedPnl,
        BigDecimal returnPercent,
        BigDecimal weightPercent
    ) {}

    public record SectorWeight(
        String sector,
        BigDecimal marketValue,
        BigDecimal weightPercent
    ) {}

    public record TopSymbol(
        String symbol,
        BigDecimal weightPercent
    ) {}

    public record TopSector(
        String sector,
        BigDecimal weightPercent
    ) {}

    public record Concentration(
        TopSymbol topSymbol,
        BigDecimal symbolHerfindahl,
        TopSector topSector,
        BigDecimal sectorHerfindahl
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Consolidated(
        Totals totals,
        List<Holding> holdings,
        List<SectorWeight> sectors,
        Concentration concentration,
        List<String> unpriced,
        List<Allocation> analysisAllocations
    ) {}

    public record PortfolioPerformance(
        String id,
        String name,
        Totals totals,
        List<Holding> holdings,
        List<SectorWeight> sectors,
        Concentration concentration,
        List<String> unpriced
    ) {}

    public static HoldingsPerformanceResponse empty() {
        return new HoldingsPerformanceResponse(null, "USD", null, List.of());
    }

    /** Whether the answer covers exactly the requested portfolios and has every valuation part. */
    public boolean isComplete(List<String> portfolioIds) {
        return asOf != null && consolidated != null && portfolios != null
            && consolidated.totals() != null && consolidated.holdings() != null && consolidated.unpriced() != null
            && portfolios.stream().allMatch(item -> item != null && item.totals() != null && item.holdings() != null
                && item.unpriced() != null)
            && portfolios.stream().filter(Objects::nonNull).map(PortfolioPerformance::id).collect(Collectors.toList())
                .equals(portfolioIds)
            && Set.copyOf(portfolioIds).size() == portfolioIds.size();
    }
}
