package com.github.marcel615.quantpilot.analysis.dto.response;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Risk and return metrics of a confirmed portfolio over completed trading days, as Analytics calculated them. */
public record PortfolioRiskResponse(
    ConfirmedConditions conditions,
    DataPeriod dataPeriod,
    Portfolio portfolio,
    CrashDays crashDays,
    CoDecline coDecline,
    List<Holding> holdings,
    Correlation correlation,
    SectorConcentration sectorConcentration
) {
    public record DataPeriod(
        String startDate,
        String endDate,
        Integer tradingDays,
        Integer returnDays
    ) {}

    public record Portfolio(
        Double cumulativeReturn,
        Double dailyVolatility,
        Double annualizedVolatility,
        Drawdown maxDrawdown
    ) {}

    public record Drawdown(
        Double value,
        String peakDate,
        String troughDate
    ) {}

    public record CrashDays(
        Double boundary,
        Integer count,
        Double averageReturn,
        Double worstReturn,
        String worstDate
    ) {}

    public record CoDecline(
        Integer days,
        Double ratio
    ) {}

    public record Holding(
        String symbol,
        BigDecimal weightPercent,
        String sector,
        Double cumulativeReturn,
        Double annualizedVolatility,
        Double maxDrawdown,
        Double crashDayAverageReturn,
        Double crashDayDeclineRatio
    ) {}

    public record Correlation(
        List<String> symbols,
        List<List<Double>> matrix,
        Double averagePairwise
    ) {}

    public record SectorWeight(
        String sector,
        BigDecimal weightPercent
    ) {}

    public record SectorConcentration(
        List<SectorWeight> sectors,
        SectorWeight largestSector,
        Double herfindahlIndex
    ) {}

    /** Whether every part the screen relies on is present; co-decline, crash-day averages and correlations may be null. */
    public boolean isComplete(List<String> requested) {
        return conditions != null && conditions.isComplete(requested)
            && dataPeriod != null && dataPeriod.tradingDays() != null && dataPeriod.returnDays() != null
            && portfolio != null && portfolio.cumulativeReturn() != null && portfolio.annualizedVolatility() != null
            && portfolio.maxDrawdown() != null && portfolio.maxDrawdown().value() != null
            && crashDays != null && crashDays.boundary() != null && crashDays.count() != null
            && holdingsComplete(requested) && correlationComplete(requested) && sectorsComplete();
    }

    private boolean holdingsComplete(List<String> requested) {
        return holdings != null && holdings.size() == requested.size()
            && holdings.stream().allMatch(item -> item != null && item.symbol() != null && item.weightPercent() != null
                && item.sector() != null && item.cumulativeReturn() != null && item.annualizedVolatility() != null
                && item.maxDrawdown() != null)
            && holdings.stream().map(Holding::symbol).toList().equals(requested);
    }

    private boolean correlationComplete(List<String> requested) {
        return correlation != null && requested.equals(correlation.symbols()) && correlation.matrix() != null
            && correlation.matrix().size() == requested.size()
            && correlation.matrix().stream().allMatch(row -> row != null && row.size() == requested.size());
    }

    private boolean sectorsComplete() {
        return sectorConcentration != null && sectorConcentration.sectors() != null
            && !sectorConcentration.sectors().isEmpty()
            && sectorConcentration.sectors().stream()
                .allMatch(item -> item != null && item.sector() != null && item.weightPercent() != null)
            && sectorConcentration.largestSector() != null
            && Objects.nonNull(sectorConcentration.herfindahlIndex());
    }
}
