package com.github.marcel615.quantpilot.portfolio.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;

/** The change of a revision compared with keeping what it replaced, from the change onward. */
public final class FollowUp {
    private FollowUp() {}

    /** A weight (basis WEIGHT) or a quantity (basis QUANTITY) of a symbol. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Position(String symbol, BigDecimal weightPercent, BigDecimal quantity) {}

    public record Calculation(String basis, List<Position> before, List<Position> after, Instant changedAt,
                              Instant until) {}

    public record Weight(String symbol, BigDecimal weightPercent) {}

    public record Side(
        List<Weight> positions,
        BigDecimal baseValue,
        BigDecimal endValue,
        BigDecimal profitLoss,
        PortfolioComparisonResponse.Metrics metrics
    ) {}

    public record Point(String date, BigDecimal kept, BigDecimal changed) {}

    public record Report(
        String basis,
        String baseDate,
        String endDate,
        String endReason,
        Integer tradingDays,
        Integer returnDays,
        Side kept,
        Side changed,
        PortfolioComparisonResponse.Difference difference,
        BigDecimal netTrade,
        List<Point> values
    ) {
        /** Whether the answer is the whole comparison of the requested basis. */
        public boolean isComplete(String expectedBasis) {
            boolean quantity = "QUANTITY".equals(expectedBasis);
            return expectedBasis.equals(basis) && baseDate != null && endDate != null
                && ("LATEST".equals(endReason) || "NEXT_CHANGE".equals(endReason))
                && tradingDays != null && returnDays != null && returnDays >= 20 && tradingDays == returnDays + 1
                && sideComplete(kept, quantity) && sideComplete(changed, quantity)
                && difference != null && difference.cumulativeReturnPoints() != null
                && difference.annualizedVolatilityPoints() != null && difference.maxDrawdownPoints() != null
                && (netTrade != null) == quantity
                && values != null && values.size() == tradingDays
                && values.stream().allMatch(point -> point != null && point.date() != null && point.kept() != null
                    && point.changed() != null)
                && baseDate.equals(values.get(0).date()) && endDate.equals(values.get(values.size() - 1).date());
        }

        private static boolean sideComplete(Side side, boolean quantity) {
            return side != null && side.positions() != null && !side.positions().isEmpty()
                && side.positions().stream().allMatch(item -> item != null && item.symbol() != null
                    && item.weightPercent() != null)
                && (side.baseValue() != null && side.endValue() != null && side.profitLoss() != null) == quantity
                && (side.baseValue() == null && side.endValue() == null && side.profitLoss() == null) == !quantity
                && side.metrics() != null && side.metrics().cumulativeReturn() != null
                && side.metrics().annualizedVolatility() != null && side.metrics().maxDrawdown() != null
                && side.metrics().maxDrawdown().value() != null;
        }
    }

    /** The comparison of one revision; {@code until} is when the next revision replaced it. */
    public record Result(int revision, Instant changedAt, Instant until, Report report) {}
}
