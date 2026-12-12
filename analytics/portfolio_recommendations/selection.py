"""Screen on the selection period alone. No validation data enters this module."""

from dataclasses import dataclass
from decimal import Decimal
from collections.abc import Sequence

from conditions.portfolio import ConfirmedConditions
from downside.weight_study import WEIGHTS
from portfolio_risk.metrics import cumulative_return, daily_returns, drawdown_details
from portfolio_risk.service import Prices


@dataclass(frozen=True)
class Option:
    symbol: str
    weight: int
    growth: Decimal
    reduction: Decimal


def screen(
    conditions: ConfirmedConditions, prices: Prices, candidates: set[str]
) -> list[Option]:
    dates = [day.isoformat() for day in prices.days]
    weights = conditions["weights"]
    minimum = weights.get("minimumWeightPercent", Decimal(0))
    held = [
        (item["weightPercent"] / 100, daily_returns(prices.closes[item["symbol"]]))
        for item in weights["allocations"]
    ]
    base = [
        sum((w * returns[i] for w, returns in held), Decimal(0))
        for i in range(len(dates) - 1)
    ]
    eligible = {
        symbol: daily_returns(prices.closes[symbol])
        for symbol in candidates
        if prices.closes[symbol][-1] >= prices.closes[symbol][0]
    }
    options = []
    for percent in WEIGHTS:
        if any(w * (100 - percent) < minimum for w, _ in held):
            continue
        share = Decimal(percent) / 100
        cash = [(1 - share) * r for r in base]
        cash_return = cumulative_return(cash)
        cash_drawdown = drawdown_details(cash, dates)[0]
        for symbol, returns in eligible.items():
            mixed = [core + share * r for core, r in zip(cash, returns, strict=True)]
            growth = cumulative_return(mixed)
            reduction = cash_drawdown - drawdown_details(mixed, dates)[0]
            if growth >= cash_return and reduction > 0:
                options.append(Option(symbol, percent, growth, reduction))
    return options


@dataclass(frozen=True)
class Pick:
    profile: str
    option: Option
    return_rank: int
    drawdown_rank: int


def rank(options: Sequence[Option]) -> list[Pick]:
    """Competition ranks share ties. Use the QP-16 ordering to resolve tied profile scores."""
    if not options:
        return []
    growth = sorted((o.growth for o in options), reverse=True)
    defense = sorted((o.reduction for o in options), reverse=True)
    growth_rank = {value: i for i, value in reversed(list(enumerate(growth, 1)))}
    defense_rank = {value: i for i, value in reversed(list(enumerate(defense, 1)))}
    result = []
    for profile in ("RETURN", "BALANCED", "STABILITY"):
        scored = []
        for o in options:
            r, d = growth_rank[o.growth], defense_rank[o.reduction]
            score = {"RETURN": r, "BALANCED": r + d, "STABILITY": d}[profile]
            scored.append(((score, d, r, o.weight, o.symbol), Pick(profile, o, r, d)))
        result.append(min(scored, key=lambda item: item[0])[1])
    return result
