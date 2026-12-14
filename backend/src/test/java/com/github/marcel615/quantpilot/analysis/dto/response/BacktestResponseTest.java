package com.github.marcel615.quantpilot.analysis.dto.response;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import com.github.marcel615.quantpilot.analysis.dto.Allocation;
import com.github.marcel615.quantpilot.analysis.dto.AnalysisPeriod;
import com.github.marcel615.quantpilot.analysis.dto.request.BacktestRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.BacktestResponse.Strategy;
import com.github.marcel615.quantpilot.analysis.dto.response.BacktestResponse.ValuePoint;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioRiskResponse.DataPeriod;
import org.junit.jupiter.api.Test;

class BacktestResponseTest {
    private static final BigDecimal CAPITAL = new BigDecimal("100.00");
    private static final LocalDate FIRST = LocalDate.of(2024, 1, 1);
    private static final LocalDate LAST = FIRST.plusDays(21);
    private static final DataPeriod PERIOD = new DataPeriod(FIRST.toString(), LAST.toString(), 21, 20);
    private static final String NAME = "\u00a0" + "📈".repeat(58) + "\u00a0";
    private static final List<Allocation> ALLOCATIONS = List.of(new Allocation("SPY", new BigDecimal("100.00")));
    private static final BacktestRequest.Strategy INPUT =
        new BacktestRequest.Strategy(NAME, ALLOCATIONS, CAPITAL, BigDecimal.ZERO, "MONTHLY");
    private static final BacktestRequest REQUEST = new BacktestRequest(
        new AnalysisPeriod(FIRST.toString(), LAST.toString()), List.of(INPUT, INPUT));

    private static List<ValuePoint> days() {
        return IntStream.rangeClosed(0, 21)
            .filter(offset -> offset != 10)
            .mapToObj(offset -> new ValuePoint(FIRST.plusDays(offset), CAPITAL))
            .toList();
    }

    private static Strategy strategy(List<Allocation> allocations, String cadence, List<ValuePoint> values) {
        return new Strategy(NAME, allocations, CAPITAL, BigDecimal.ZERO, cadence,
            CAPITAL, CAPITAL, BigDecimal.ZERO, 0.0, 0.0, values);
    }

    @Test
    void validatesAnExactUnicodeNameAndEquivalentDecimalScales() {
        List<Allocation> allocations = List.of(new Allocation("SPY", new BigDecimal("100")));
        Strategy result = strategy(allocations, "MONTHLY", days());

        assertTrue(new BacktestResponse(PERIOD, List.of(result, result)).isComplete(REQUEST));
    }

    @Test
    void rejectsAStartedComparisonWithDifferentAllocationsSchedulesOrDates() {
        Strategy correct = strategy(ALLOCATIONS, "MONTHLY", days());
        List<ValuePoint> shifted = new ArrayList<>(days());
        shifted.set(9, new ValuePoint(FIRST.plusDays(10), CAPITAL));
        Strategy[] mismatches = {
            strategy(List.of(new Allocation("AGG", new BigDecimal("100"))), "MONTHLY", days()),
            strategy(ALLOCATIONS, "QUARTERLY", days()),
            strategy(ALLOCATIONS, "MONTHLY", shifted)
        };

        for (Strategy mismatch : mismatches) {
            assertFalse(new BacktestResponse(PERIOD, List.of(correct, mismatch)).isComplete(REQUEST));
        }
    }
}
