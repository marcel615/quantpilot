package com.github.marcel615.quantpilot.analysis.dto.response;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.request.BacktestRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioRiskResponse.DataPeriod;

public record BacktestResponse(
    DataPeriod dataPeriod,
    List<Strategy> strategies
) {
    public record Strategy(
        String name,
        List<Allocation> allocations,
        BigDecimal initialInvestment,
        BigDecimal monthlyContribution,
        String rebalance,
        BigDecimal finalValue,
        BigDecimal investedCapital,
        BigDecimal profitLoss,
        Double timeWeightedReturn,
        Double maxDrawdown,
        List<ValuePoint> values
    ) {
        private boolean complete(BacktestRequest.Strategy requested, DataPeriod period) {
            return requested.name().equals(name) && matchesAllocations(requested.allocations())
                && sameAmount(initialInvestment, requested.initialInvestment())
                && sameAmount(monthlyContribution, requested.monthlyContribution())
                && rebalance != null && rebalance.equals(requested.rebalance())
                && finalValue != null && investedCapital != null && profitLoss != null
                && timeWeightedReturn != null && Double.isFinite(timeWeightedReturn)
                && maxDrawdown != null && Double.isFinite(maxDrawdown)
                && values != null && values.size() == period.tradingDays()
                && values.stream().allMatch(point -> point != null && point.date() != null && point.value() != null)
                && values.get(0).date().toString().equals(period.startDate())
                && values.get(values.size() - 1).date().toString().equals(period.endDate());
        }

        private boolean matchesAllocations(List<Allocation> requested) {
            if (allocations == null || allocations.size() != requested.size()) {
                return false;
            }
            for (int index = 0; index < allocations.size(); index++) {
                Allocation actual = allocations.get(index);
                Allocation expected = requested.get(index);
                if (actual == null || actual.symbol() == null || !actual.symbol().equals(expected.symbol())
                    || !sameAmount(actual.weightPercent(), expected.weightPercent())) {
                    return false;
                }
            }
            return true;
        }

        private List<LocalDate> dates() {
            return values.stream().map(ValuePoint::date).toList();
        }

        private static boolean sameAmount(BigDecimal actual, BigDecimal expected) {
            return actual != null && expected != null && actual.compareTo(expected) == 0;
        }
    }

    public record ValuePoint(LocalDate date, BigDecimal value) {}

    public boolean isComplete(BacktestRequest request) {
        if (dataPeriod == null || dataPeriod.startDate() == null || dataPeriod.endDate() == null
            || dataPeriod.tradingDays() == null || dataPeriod.tradingDays() < 21 || dataPeriod.returnDays() == null
            || dataPeriod.returnDays() != dataPeriod.tradingDays() - 1
            || strategies == null || strategies.isEmpty() || strategies.size() != request.strategies().size()) {
            return false;
        }
        for (int index = 0; index < strategies.size(); index++) {
            Strategy strategy = strategies.get(index);
            if (strategy == null || !strategy.complete(request.strategies().get(index), dataPeriod)) {
                return false;
            }
        }
        List<LocalDate> dates = strategies.get(0).dates();
        for (int index = 1; index < dates.size(); index++) {
            if (!dates.get(index).isAfter(dates.get(index - 1))) {
                return false;
            }
        }
        return strategies.stream().skip(1).allMatch(strategy -> strategy.dates().equals(dates));
    }
}
