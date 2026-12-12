"""Price every portfolio of a comparison on the same completed sessions and compare them."""

from collections.abc import Callable, Sequence
from datetime import date
from typing import Any

from conditions.portfolio import ConfirmedConditions
from portfolio_risk.service import Prices, data_period, load_prices

from .metrics import ComparisonMetrics, describe, difference, evaluate
from .scenarios import Scenario, base_positions, cash_position, comparison_symbols


def compare_portfolios(
    conditions: ConfirmedConditions,
    scenarios: Sequence[Scenario],
    get: Callable[[str, dict[str, Any]], str],
    today: date,
) -> dict[str, Any]:
    """The base portfolio and each scenario over the same completed sessions; `today` is excluded.

    Every symbol of every portfolio needs a price on every session, so all portfolios share one period.
    """
    symbols, fields = comparison_symbols(conditions, scenarios)
    prices = load_prices(symbols, conditions["period"], fields, get, today)
    return compare_prices(conditions, scenarios, prices)


def compare_prices(
    conditions: ConfirmedConditions, scenarios: Sequence[Scenario], prices: Prices
) -> dict[str, Any]:
    """Calculate on a supplied window, including its initial close."""
    dates = [day.isoformat() for day in prices.days]

    def metrics_of(positions: Sequence[Any]) -> ComparisonMetrics:
        return evaluate(positions, prices.closes, dates)

    held = base_positions(conditions)
    base = metrics_of(held)
    results = []
    for scenario in scenarios:
        metrics = metrics_of(scenario.positions)
        result: dict[str, Any] = {
            "name": scenario.name,
            "type": scenario.type,
            "positions": describe(scenario.positions),
            "metrics": metrics,
            "versusBase": difference(metrics, base),
            "matchedCash": None,
            "versusMatchedCash": None,
        }
        if scenario.matched_cash_percent is not None:
            cash_positions = cash_position(conditions, scenario.matched_cash_percent)
            cash = metrics_of(cash_positions)
            result["matchedCash"] = {
                "cashPercent": scenario.matched_cash_percent,
                "positions": describe(cash_positions),
                "metrics": cash,
                "versusBase": difference(cash, base),
            }
            result["versusMatchedCash"] = difference(metrics, cash)
        results.append(result)
    return {
        "conditions": conditions,
        "dataPeriod": data_period(prices.days),
        "base": {"positions": describe(held), "metrics": base},
        "scenarios": results,
    }
