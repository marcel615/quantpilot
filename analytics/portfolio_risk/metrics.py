"""Pure risk and return calculations on aligned daily prices."""

from collections.abc import Sequence
from dataclasses import dataclass
from decimal import Decimal
from math import fsum, sqrt
from typing import TypedDict

TRADING_DAYS_PER_YEAR = 252
CRASH_RATE_DENOMINATOR = 10  # the lowest tenth of daily returns bounds a crash day
UNCLASSIFIED = "미분류"


class DrawdownResult(TypedDict):
    value: float
    peakDate: str | None
    troughDate: str | None


class CrashSummary(TypedDict):
    boundary: float
    count: int
    averageReturn: float | None
    worstReturn: float | None
    worstDate: str | None


class CoDecline(TypedDict):
    days: int
    ratio: float


class PortfolioSummary(TypedDict):
    cumulativeReturn: float
    dailyVolatility: float
    annualizedVolatility: float
    maxDrawdown: DrawdownResult


class HoldingSummary(TypedDict):
    symbol: str
    weightPercent: Decimal
    sector: str
    cumulativeReturn: float
    annualizedVolatility: float
    maxDrawdown: float
    crashDayAverageReturn: float | None
    crashDayDeclineRatio: float | None


class Correlation(TypedDict):
    symbols: list[str]
    matrix: list[list[float | None]]
    averagePairwise: float | None


class SectorWeight(TypedDict):
    sector: str
    weightPercent: Decimal


class SectorConcentration(TypedDict):
    sectors: list[SectorWeight]
    largestSector: SectorWeight
    herfindahlIndex: float


class RiskMetrics(TypedDict):
    portfolio: PortfolioSummary
    crashDays: CrashSummary
    coDecline: CoDecline | None
    holdings: list[HoldingSummary]
    correlation: Correlation
    sectorConcentration: SectorConcentration


@dataclass(frozen=True)
class Holding:
    symbol: str
    weight_percent: Decimal
    sector: str
    closes: Sequence[Decimal]


_ONE = Decimal(1)
_HUNDRED = Decimal(100)


def daily_returns(closes: Sequence[Decimal]) -> list[Decimal]:
    return [closes[i] / closes[i - 1] - _ONE for i in range(1, len(closes))]


def cumulative_return(returns: Sequence[Decimal]) -> Decimal:
    value = _ONE
    for item in returns:
        value *= _ONE + item
    return value - _ONE


def sample_stdev(values: Sequence[Decimal]) -> float:
    numbers = [float(item) for item in values]
    mean = fsum(numbers) / len(numbers)
    return sqrt(fsum((item - mean) ** 2 for item in numbers) / (len(numbers) - 1))


def max_drawdown(returns: Sequence[Decimal], dates: Sequence[str]) -> DrawdownResult:
    """Largest fall from the running peak; `dates` holds the base date, then one date per return."""
    worst, peak, trough = drawdown_details(returns, dates)
    return {"value": float(worst), "peakDate": peak, "troughDate": trough}


def drawdown_details(
    returns: Sequence[Decimal], dates: Sequence[str]
) -> tuple[Decimal, str | None, str | None]:
    """Keep full precision for comparisons before converting to JSON numbers."""
    value = peak = _ONE
    peak_date = dates[0]
    worst = Decimal(0)
    worst_dates: tuple[str | None, str | None] = (None, None)
    for item, day in zip(returns, dates[1:]):
        value *= _ONE + item
        if value > peak:
            peak, peak_date = value, day
        fall = _ONE - value / peak
        if fall > worst:
            worst, worst_dates = fall, (peak_date, day)
    return worst, worst_dates[0], worst_dates[1]


def crash_boundary(returns: Sequence[Decimal]) -> Decimal:
    """The ceil(n / 10)-th smallest return."""
    count = -(-len(returns) // CRASH_RATE_DENOMINATOR)
    return sorted(returns)[count - 1]


def pearson(first: Sequence[Decimal], second: Sequence[Decimal]) -> float | None:
    """Correlation of two return series; None when either never changes in float precision."""
    if len(set(first)) == 1 or len(set(second)) == 1:
        return None
    a_values = [float(item) for item in first]
    b_values = [float(item) for item in second]
    mean_a = fsum(a_values) / len(a_values)
    mean_b = fsum(b_values) / len(b_values)
    covariance = fsum((a - mean_a) * (b - mean_b) for a, b in zip(a_values, b_values))
    spread = sqrt(fsum((a - mean_a) ** 2 for a in a_values)) * sqrt(
        fsum((b - mean_b) ** 2 for b in b_values)
    )
    if spread == 0:  # distinct decimals can still collapse to equal floats
        return None
    return max(-1.0, min(1.0, covariance / spread))


def sector_concentration(holdings: Sequence[Holding]) -> SectorConcentration:
    totals: dict[str, Decimal] = {}
    for holding in holdings:
        sector = holding.sector or UNCLASSIFIED
        totals[sector] = totals.get(sector, Decimal(0)) + holding.weight_percent
    sectors: list[SectorWeight] = [
        {"sector": name, "weightPercent": weight}
        for name, weight in sorted(totals.items(), key=lambda item: (-item[1], item[0]))
    ]
    index = fsum((float(item["weightPercent"]) / 100) ** 2 for item in sectors)
    return {"sectors": sectors, "largestSector": sectors[0], "herfindahlIndex": index}


def _mean(values: Sequence[Decimal]) -> float:
    return float(sum(values, Decimal(0)) / len(values))


def analyze(holdings: Sequence[Holding], dates: Sequence[str]) -> RiskMetrics:
    """Daily-rebalanced portfolio metrics; every holding has one close per date."""
    per_holding = [daily_returns(holding.closes) for holding in holdings]
    weights = [holding.weight_percent / _HUNDRED for holding in holdings]
    days = len(dates) - 1
    portfolio = [
        sum(
            (weight * returns[day] for weight, returns in zip(weights, per_holding)),
            Decimal(0),
        )
        for day in range(days)
    ]
    daily = sample_stdev(portfolio)

    boundary = crash_boundary(portfolio)
    crash = [day for day, item in enumerate(portfolio) if item <= boundary and item < 0]
    crash_summary: CrashSummary = {
        "boundary": float(boundary),
        "count": len(crash),
        "averageReturn": None,
        "worstReturn": None,
        "worstDate": None,
    }
    if crash:
        worst = min(crash, key=lambda day: portfolio[day])
        crash_summary["averageReturn"] = _mean([portfolio[day] for day in crash])
        crash_summary["worstReturn"] = float(portfolio[worst])
        crash_summary["worstDate"] = dates[worst + 1]

    co_decline: CoDecline | None = None
    if len(holdings) > 1:
        together = sum(
            all(returns[day] < 0 for returns in per_holding) for day in range(days)
        )
        co_decline = {"days": together, "ratio": together / days}

    summaries: list[HoldingSummary] = []
    for holding, returns in zip(holdings, per_holding):
        summaries.append(
            {
                "symbol": holding.symbol,
                "weightPercent": holding.weight_percent,
                "sector": holding.sector or UNCLASSIFIED,
                "cumulativeReturn": float(cumulative_return(returns)),
                "annualizedVolatility": sample_stdev(returns)
                * sqrt(TRADING_DAYS_PER_YEAR),
                "maxDrawdown": max_drawdown(returns, dates)["value"],
                "crashDayAverageReturn": (
                    _mean([returns[day] for day in crash]) if crash else None
                ),
                "crashDayDeclineRatio": (
                    sum(returns[day] < 0 for day in crash) / len(crash)
                    if crash
                    else None
                ),
            }
        )

    matrix: list[list[float | None]] = [
        [pearson(a, b) for b in per_holding] for a in per_holding
    ]
    pairs = [
        value
        for row, line in enumerate(matrix)
        for column, value in enumerate(line)
        if column > row and value is not None
    ]
    return {
        "portfolio": {
            "cumulativeReturn": float(cumulative_return(portfolio)),
            "dailyVolatility": daily,
            "annualizedVolatility": daily * sqrt(TRADING_DAYS_PER_YEAR),
            "maxDrawdown": max_drawdown(portfolio, dates),
        },
        "crashDays": crash_summary,
        "coDecline": co_decline,
        "holdings": summaries,
        "correlation": {
            "symbols": [holding.symbol for holding in holdings],
            "matrix": matrix,
            "averagePairwise": fsum(pairs) / len(pairs) if pairs else None,
        },
        "sectorConcentration": sector_concentration(holdings),
    }
