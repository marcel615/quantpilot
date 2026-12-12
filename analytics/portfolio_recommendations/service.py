"""Read in-memory IEX bars and evaluate frozen allocations on subsequent sessions."""

from collections.abc import Callable
from datetime import date
from decimal import Decimal
from typing import Any
from zoneinfo import ZoneInfo

from conditions.portfolio import ConfirmedConditions
from downside.standalone_performance import (
    LOOKBACK_YEARS,
    evaluate_standalone,
    years_before,
)
from downside.universe import EXPANDED_WEIGHT_STUDY_CANDIDATES
from market_data.alpaca import DataError, fetch_calendar
from market_data.pipeline import Query, collect_mode, trading_days
from portfolio_comparison.scenarios import Scenario, Position, cash_position
from portfolio_comparison.service import compare_prices
from portfolio_risk.service import (
    CLOSE_COLUMN,
    MARKET_ZONE,
    DataSourceUnavailable,
    Prices,
    load_prices,
)
from .selection import Pick, rank, screen

BASELINE = EXPANDED_WEIGHT_STUDY_CANDIDATES
EXPANDED = BASELINE.union(
    (
        "TIP",
        "MUB",
        "EMB",
        "BIL",
        "IEI",
        "GOVT",
        "VCIT",
        "VCSH",
        "IAU",
        "USMV",
        "SPLV",
        "VIG",
        "SCHD",
        "VEA",
        "IEMG",
    )
)
Getter = Callable[[str, dict[str, Any]], str]
History = dict[str, dict[date, Decimal]]


def _history(
    get: Getter, symbols: set[str], days: list[date], require_raw: bool = False
) -> History:
    query = Query(tuple(symbols), days[0], days[-1])
    expected = {(s, d) for s in symbols for d in days}
    zone = ZoneInfo(MARKET_ZONE)

    def batch(url: str, params: dict[str, Any]) -> str:
        return get(url, {**params, "limit": 10000})

    split, _ = collect_mode(
        batch, query, zone, "split", expected, require_complete=False
    )
    if require_raw:
        raw, _ = collect_mode(
            batch, query, zone, "raw", expected, require_complete=False
        )
        expected.intersection_update(raw)
    result: History = {s: {} for s in symbols}
    for symbol, day in expected.intersection(split):
        result[symbol][day] = Decimal(split[symbol, day][CLOSE_COLUMN])
    return result


def _long_term(
    get: Getter, selected: set[str], end: date
) -> dict[str, list[dict[str, Any]]]:
    if not selected:
        return {}
    start = years_before(end, max(LOOKBACK_YEARS))
    _, calendar = fetch_calendar(get, start, end)
    days = sorted(trading_days(calendar, Query(tuple(selected), start, end)))
    if days[-1] != end:
        raise DataError("Inconsistent calendar cutoff")
    report = evaluate_standalone(_history(get, selected, days, True), days, end)
    result: dict[str, list[dict[str, Any]]] = {s: [] for s in selected}
    for years in LOOKBACK_YEARS:
        for symbol in selected:
            metrics = (
                report["windows"][f"{years}y"]["candidates"][symbol]["metrics"] or {}
            )
            result[symbol].append(
                {
                    "years": years,
                    "cumulativeReturn": metrics.get("cumulative_return"),
                    "maxDrawdown": metrics.get("maximum_drawdown"),
                }
            )
    return result


def _window(held: Prices, history: History, interval: slice) -> Prices:
    days = held.days[interval]
    closes = {s: values[interval] for s, values in held.closes.items()}
    closes.update(
        {
            s: [values[d] for d in days]
            for s, values in history.items()
            if all(d in values for d in days)
        }
    )
    return Prices(days, closes)


def _evaluate(
    conditions: ConfirmedConditions, prices: Prices, picks: list[Pick]
) -> dict[str, Any]:
    scenarios = []
    for pick in picks:
        symbol = pick.option.symbol
        if symbol in prices.closes:
            percent = Decimal(pick.option.weight)
            positions = (
                *cash_position(conditions, percent)[:-1],
                Position(symbol, percent),
            )
            scenarios.append(
                Scenario(pick.profile, "CANDIDATE", positions, percent, {})
            )
    return compare_prices(conditions, scenarios, prices)


def recommend(
    conditions: ConfirmedConditions, get: Getter, today: date
) -> dict[str, Any]:
    symbols = conditions["symbols"]
    held = load_prices(
        symbols,
        conditions["period"],
        {s: f"symbols[{i}]" for i, s in enumerate(symbols)},
        get,
        today,
    )
    cutoff = (len(held.days) - 1) * 4 // 5
    try:
        history = _history(get, set(EXPANDED).difference(symbols), held.days)
        selection = _window(held, history, slice(None, cutoff + 1))
        available = set(history).intersection(selection.closes)
        options = screen(conditions, selection, available)
        picks = rank(options)
        long_term = _long_term(
            get, {p.option.symbol for p in picks}, selection.days[-1]
        )
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None

    before = _evaluate(conditions, selection, picks)
    after = _evaluate(conditions, _window(held, history, slice(cutoff, None)), picks)
    validations = {item["name"]: item for item in after["scenarios"]}
    return {
        "conditions": conditions,
        "status": "OK" if picks else "NO_MATCH" if available else "INSUFFICIENT_DATA",
        "selectionPeriod": before["dataPeriod"],
        "validationPeriod": after["dataPeriod"],
        "selectionBase": before["base"],
        "validationBase": after["base"],
        "pools": [
            {
                "size": len(pool),
                "available": len(available.intersection(pool)),
                "qualified": sum(o.symbol in pool for o in options),
            }
            for pool in (BASELINE, EXPANDED)
        ],
        "recommendations": [
            {
                "profile": p.profile,
                "symbol": p.option.symbol,
                "weightPercent": p.option.weight,
                "returnRank": p.return_rank,
                "drawdownRank": p.drawdown_rank,
                "selection": scenario,
                "validation": validations.get(p.profile),
                "longTerm": long_term[p.option.symbol],
            }
            for p, scenario in zip(picks, before["scenarios"], strict=True)
        ],
    }
