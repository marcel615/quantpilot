"""Compare fixed allocations on a shared, complete set of historical daily closes."""

from collections.abc import Callable
from datetime import date
from decimal import Decimal, DecimalException
from math import isfinite
from typing import Any

from portfolio_risk.metrics import cumulative_return, max_drawdown
from portfolio_risk.service import Prices, data_period, load_prices

from .request import CENT, Request, Strategy


class CalculationFailed(Exception):
    """The supplied price series could not produce a valid monetary result."""


def backtest(
    request: Request, get: Callable[[str, dict[str, Any]], str], today: date
) -> dict[str, Any]:
    fields: dict[str, str] = {}
    for index, strategy in enumerate(request.strategies):
        for position, allocation in enumerate(strategy.allocations):
            fields.setdefault(
                allocation["symbol"],
                f"strategies[{index}].allocations[{position}].symbol",
            )
    prices = load_prices(list(fields), request.period, fields, get, today)
    try:
        return {
            "dataPeriod": data_period(prices.days),
            "strategies": [
                simulate(strategy, prices) for strategy in request.strategies
            ],
        }
    except DecimalException:
        raise CalculationFailed from None


def cycle(day: date, cadence: str) -> tuple[int, int]:
    return (
        day.year,
        (day.month - 1) // {"MONTHLY": 1, "QUARTERLY": 3, "ANNUAL": 12}[cadence],
    )


def simulate(strategy: Strategy, prices: Prices) -> dict[str, Any]:
    """Trade at scheduled closes using only pre-set weights and already observed prices."""
    closes = [prices.closes[item["symbol"]] for item in strategy.allocations]
    weights = [item["weightPercent"] / 100 for item in strategy.allocations]
    invested = strategy.initial_investment + strategy.monthly_contribution
    positions = [invested * weight for weight in weights]
    dates = [day.isoformat() for day in prices.days]
    values = [invested.quantize(CENT)]
    returns: list[Decimal] = []
    for index, (previous, day) in enumerate(zip(prices.days, prices.days[1:]), start=1):
        before = sum(positions)
        positions = [
            value * series[index] / series[index - 1]
            for value, series in zip(positions, closes)
        ]
        marked = sum(positions, Decimal(0))
        returns.append(marked / before - 1 if before else Decimal(0))
        deposit = (
            strategy.monthly_contribution
            if (day.year, day.month) != (previous.year, previous.month)
            else Decimal(0)
        )
        invested += deposit
        if strategy.rebalance != "NONE" and cycle(day, strategy.rebalance) != cycle(
            previous, strategy.rebalance
        ):
            positions = [(marked + deposit) * weight for weight in weights]
        elif deposit:
            positions = [
                value + deposit * weight for value, weight in zip(positions, weights)
            ]
        values.append((marked + deposit).quantize(CENT))
    final = values[-1]
    time_weighted = float(cumulative_return(returns))
    if not isfinite(time_weighted):
        raise CalculationFailed
    return {
        "name": strategy.name,
        "allocations": strategy.allocations,
        "initialInvestment": strategy.initial_investment,
        "monthlyContribution": strategy.monthly_contribution,
        "rebalance": strategy.rebalance,
        "finalValue": final,
        "investedCapital": invested,
        "profitLoss": final - invested,
        "timeWeightedReturn": time_weighted,
        "maxDrawdown": max_drawdown(returns, dates)["value"],
        "values": [{"date": day, "value": value} for day, value in zip(dates, values)],
    }
