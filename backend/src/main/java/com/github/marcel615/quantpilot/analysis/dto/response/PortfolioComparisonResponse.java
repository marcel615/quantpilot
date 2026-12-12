package com.github.marcel615.quantpilot.analysis.dto.response;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonScenarioRequest;

/** Performance of the confirmed portfolio and of each compared portfolio over the same completed trading days. */
public record PortfolioComparisonResponse(
    ConfirmedConditions conditions,
    DataPeriod dataPeriod,
    Portfolio base,
    List<ScenarioResult> scenarios
) {
    private static final String CANDIDATE = "CANDIDATE";

    public record DataPeriod(
        String startDate,
        String endDate,
        Integer tradingDays,
        Integer returnDays
    ) {}

    public record Position(
        String symbol,
        String kind,
        BigDecimal weightPercent
    ) {}

    public record Drawdown(
        Double value,
        String peakDate,
        String troughDate
    ) {}

    public record Metrics(
        Double cumulativeReturn,
        Double annualizedVolatility,
        Drawdown maxDrawdown
    ) {}

    /** Percentage points of a portfolio over the one it is compared with. */
    public record Difference(
        Double cumulativeReturnPoints,
        Double annualizedVolatilityPoints,
        Double maxDrawdownPoints
    ) {}

    public record Portfolio(
        List<Position> positions,
        Metrics metrics
    ) {}

    /** The same-sized cash holding that separates a candidate's effect into less risky assets and the new asset. */
    public record MatchedCash(
        BigDecimal cashPercent,
        List<Position> positions,
        Metrics metrics,
        Difference versusBase
    ) {}

    public record ScenarioResult(
        String name,
        String type,
        List<Position> positions,
        Metrics metrics,
        Difference versusBase,
        MatchedCash matchedCash,
        Difference versusMatchedCash
    ) {}

    /** Whether the answer covers the confirmed conditions and every requested scenario, in order. */
    public boolean isComplete(List<String> requested, List<ComparisonScenarioRequest> requestedScenarios) {
        return conditions != null && conditions.isComplete(requested)
            && dataPeriod != null && dataPeriod.tradingDays() != null && dataPeriod.returnDays() != null
            && base != null && portfolioComplete(base.positions(), base.metrics())
            && scenarios != null && requestedScenarios != null && scenarios.size() == requestedScenarios.size()
            && IntStream.range(0, requestedScenarios.size())
                .allMatch(i -> scenarioComplete(scenarios.get(i), requestedScenarios.get(i)));
    }

    private static boolean scenarioComplete(ScenarioResult item, ComparisonScenarioRequest requested) {
        return item != null && requested != null && item.name() != null && requested.name() != null
            && trimmed(item.name()).equals(trimmed(requested.name()))
            && Objects.equals(item.type(), requested.type()) && completeResult(item);
    }

    static boolean completeResult(ScenarioResult item) {
        if (!portfolioComplete(item.positions(), item.metrics()) || !differenceComplete(item.versusBase())) {
            return false;
        }
        if (!CANDIDATE.equals(item.type())) {
            return item.matchedCash() == null && item.versusMatchedCash() == null;
        }
        MatchedCash cash = item.matchedCash();
        return cash != null && cash.cashPercent() != null && portfolioComplete(cash.positions(), cash.metrics())
            && differenceComplete(cash.versusBase()) && differenceComplete(item.versusMatchedCash());
    }

    /** Analytics trims names with Python's `strip`, which also removes no-break and next-line spaces. */
    private static String trimmed(String name) {
        return name.replaceAll("^[\\p{Z}\\s\\u0085]+|[\\p{Z}\\s\\u0085]+$", "");
    }

    static boolean portfolioComplete(List<Position> positions, Metrics metrics) {
        return positions != null && !positions.isEmpty()
            && positions.stream().allMatch(item -> item != null && item.kind() != null && item.weightPercent() != null)
            && metrics != null && metrics.cumulativeReturn() != null && metrics.annualizedVolatility() != null
            && metrics.maxDrawdown() != null && metrics.maxDrawdown().value() != null;
    }

    private static boolean differenceComplete(Difference difference) {
        return difference != null && difference.cumulativeReturnPoints() != null
            && difference.annualizedVolatilityPoints() != null && difference.maxDrawdownPoints() != null;
    }
}
