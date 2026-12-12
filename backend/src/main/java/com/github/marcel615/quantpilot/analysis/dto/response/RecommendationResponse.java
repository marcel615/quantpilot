package com.github.marcel615.quantpilot.analysis.dto.response;

import java.math.BigDecimal;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse.DataPeriod;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse.Portfolio;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse.ScenarioResult;

public record RecommendationResponse(
    ConfirmedConditions conditions,
    String status,
    DataPeriod selectionPeriod,
    DataPeriod validationPeriod,
    Portfolio selectionBase,
    Portfolio validationBase,
    List<Pool> pools,
    List<Recommendation> recommendations
) {
    public record Pool(Integer size, Integer available, Integer qualified) {
        boolean complete(int expected) {
            return size != null && size == expected && available != null && available >= 0 && available <= size
                && qualified != null && qualified >= 0 && qualified <= available * 3;
        }
    }

    public record Performance(Integer years, Double cumulativeReturn, Double maxDrawdown) {
        boolean complete(int expected) {
            return years != null && years == expected && (cumulativeReturn == null) == (maxDrawdown == null);
        }
    }

    public record Recommendation(
        String profile,
        String symbol,
        Integer weightPercent,
        Integer returnRank,
        Integer drawdownRank,
        ScenarioResult selection,
        ScenarioResult validation,
        List<Performance> longTerm
    ) {
        boolean complete(String expected) {
            return expected.equals(profile) && symbol != null && !symbol.isBlank()
                && weightPercent != null && List.of(10, 15, 20).contains(weightPercent)
                && returnRank != null && returnRank > 0 && drawdownRank != null && drawdownRank > 0
                && matches(selection) && (validation == null || matches(validation))
                && longTerm != null && longTerm.size() == 2 && longTerm.get(0) != null && longTerm.get(1) != null
                && longTerm.get(0).complete(3) && longTerm.get(1).complete(5);
        }

        private boolean matches(ScenarioResult item) {
            return item != null && profile.equals(item.name()) && "CANDIDATE".equals(item.type())
                && PortfolioComparisonResponse.completeResult(item)
                && item.matchedCash().cashPercent().compareTo(BigDecimal.valueOf(weightPercent)) == 0
                && item.positions().stream().anyMatch(p -> symbol.equals(p.symbol())
                    && p.weightPercent().compareTo(BigDecimal.valueOf(weightPercent)) == 0);
        }
    }

    public boolean isComplete(List<String> requested) {
        if (conditions == null || !conditions.isComplete(requested)
            || !completeWindow(selectionPeriod, selectionBase) || !completeWindow(validationPeriod, validationBase)
            || !selectionPeriod.endDate().equals(validationPeriod.startDate())
            || pools == null || pools.size() != 2 || pools.get(0) == null || pools.get(1) == null
            || !pools.get(0).complete(35) || !pools.get(1).complete(50)
            || recommendations == null || recommendations.stream().anyMatch(item -> item == null)) {
            return false;
        }
        Pool expanded = pools.get(1);
        if (expanded.qualified() == 0) {
            String emptyStatus = expanded.available() == 0 ? "INSUFFICIENT_DATA" : "NO_MATCH";
            return emptyStatus.equals(status) && recommendations.isEmpty();
        }
        return "OK".equals(status) && recommendations.size() == 3
            && recommendations.get(0).complete("RETURN") && recommendations.get(1).complete("BALANCED")
            && recommendations.get(2).complete("STABILITY")
            && recommendations.stream().noneMatch(item -> requested.contains(item.symbol()));
    }

    private static boolean completeWindow(DataPeriod period, Portfolio base) {
        return period != null && period.startDate() != null && period.endDate() != null
            && period.tradingDays() != null && period.returnDays() != null
            && period.returnDays() >= 2 && period.tradingDays() == period.returnDays() + 1
            && base != null && PortfolioComparisonResponse.portfolioComplete(base.positions(), base.metrics());
    }
}
