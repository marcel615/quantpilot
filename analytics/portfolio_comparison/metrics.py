"""Return, volatility and drawdown of portfolios that may hold virtual cash, and their differences."""

from collections.abc import Mapping, Sequence
from decimal import Decimal
from math import sqrt
from typing import TypedDict

from portfolio_risk.metrics import (
    TRADING_DAYS_PER_YEAR,
    DrawdownResult,
    cumulative_return,
    daily_returns,
    max_drawdown,
    sample_stdev,
)

from .scenarios import Position

_HUNDRED = Decimal(100)


class PositionResult(TypedDict):
    symbol: str | None
    kind: str
    weightPercent: Decimal


class ComparisonMetrics(TypedDict):
    cumulativeReturn: float
    annualizedVolatility: float
    maxDrawdown: DrawdownResult


class Difference(TypedDict):
    cumulativeReturnPoints: float
    annualizedVolatilityPoints: float
    maxDrawdownPoints: float


def evaluate(
    positions: Sequence[Position],
    closes: Mapping[str, Sequence[Decimal]],
    dates: Sequence[str],
) -> ComparisonMetrics:
    """Daily-rebalanced portfolio metrics; cash never moves and costs are zero."""
    held = [
        (position.weight_percent / _HUNDRED, daily_returns(closes[position.symbol]))
        for position in positions
        if position.symbol is not None
    ]
    portfolio = [
        sum((weight * returns[day] for weight, returns in held), Decimal(0))
        for day in range(len(dates) - 1)
    ]
    return {
        "cumulativeReturn": float(cumulative_return(portfolio)),
        "annualizedVolatility": sample_stdev(portfolio) * sqrt(TRADING_DAYS_PER_YEAR),
        "maxDrawdown": max_drawdown(portfolio, dates),
    }


def describe(positions: Sequence[Position]) -> list[PositionResult]:
    return [
        {
            "symbol": position.symbol,
            "kind": "CASH" if position.symbol is None else "ASSET",
            "weightPercent": position.weight_percent,
        }
        for position in positions
    ]


def difference(metrics: ComparisonMetrics, reference: ComparisonMetrics) -> Difference:
    """Percentage points of `metrics` over `reference`; a positive drawdown value is a deeper fall."""
    return {
        "cumulativeReturnPoints": (
            metrics["cumulativeReturn"] - reference["cumulativeReturn"]
        )
        * 100,
        "annualizedVolatilityPoints": (
            metrics["annualizedVolatility"] - reference["annualizedVolatility"]
        )
        * 100,
        "maxDrawdownPoints": (
            metrics["maxDrawdown"]["value"] - reference["maxDrawdown"]["value"]
        )
        * 100,
    }
