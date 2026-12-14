package com.github.marcel615.quantpilot.portfolio.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.marcel615.quantpilot.analysis.dto.request.HoldingsValuationRequest;

public final class Rebalancing {
    private Rebalancing() {}

    public record Amounts(BigDecimal contribution, BigDecimal withdrawal) {}

    public record Calculation(HoldingsValuationRequest.Portfolio portfolio, Map<String, BigDecimal> targets,
                              BigDecimal contribution, BigDecimal withdrawal) {}

    public enum Mode { TRADE, BUY_ONLY, MIXED, WITHDRAW }

    public record Report(String asOf, String currency, List<String> staleSymbols, List<Scenario> scenarios) {}

    public record Scenario(Mode mode, boolean targetReached, BigDecimal additionalContribution,
                           BigDecimal cashRaised, BigDecimal cashShortfall, List<Row> rows) {}

    public record Row(String symbol, BigDecimal currentWeightPercent, BigDecimal targetWeightPercent,
                      BigDecimal afterWeightPercent, BigDecimal buyAmount, BigDecimal sellAmount,
                      BigDecimal realizedPnl) {}

    public record Ranges(Map<String, BigDecimal> tolerances) {}

    public record Alert(UUID actualId, String actualName, String planName, String symbol, BigDecimal currentWeight,
                        BigDecimal targetWeight, BigDecimal lower, BigDecimal upper) {}

    public record Alerts(String asOf, List<String> unavailablePortfolios, List<Alert> notices) {}
}
