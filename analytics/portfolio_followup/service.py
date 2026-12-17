"""Replay the compositions before and after a change from the last close known when it was made.

Only closes of completed sessions from that close on are read, so nothing that happened before the decision counts as
its result and nothing after the window changes it.
"""

from collections.abc import Callable, Mapping, Sequence
from datetime import date, datetime, time, timedelta
from decimal import ROUND_HALF_UP, Decimal, DecimalException
from math import isfinite, sqrt
from typing import Any
from zoneinfo import ZoneInfo

from conditions.portfolio import ConditionError, ConfirmedPeriod
from market_data.alpaca import DataError, fetch_calendar
from market_data.pipeline import Query, collect_mode
from portfolio_comparison.metrics import ComparisonMetrics, difference
from portfolio_risk.metrics import (
    TRADING_DAYS_PER_YEAR,
    cumulative_return,
    daily_returns,
    max_drawdown,
    sample_stdev,
)
from portfolio_risk.service import (
    CLOSE_COLUMN,
    MARKET_ZONE,
    DataSourceUnavailable,
    InsufficientData,
    Prices,
    load_prices,
)

from .request import MAX_POSITIONS, Position, Request

# Enough sessions around a long holiday weekend to find the close before the change.
CALENDAR_LOOKBACK_DAYS = 14
DEFAULT_CLOSE = time(16, 0)
CENT = Decimal("0.01")
INDEX_PLACES = Decimal("0.0001")


class CalculationFailed(Exception):
    """The price series could not produce a valid result."""


def follow_up(
    request: Request, get: Callable[[str, dict[str, Any]], str], now: datetime
) -> dict[str, Any]:
    zone = ZoneInfo(MARKET_ZONE)
    today = now.astimezone(zone).date()
    base, end, reason = _window(request, get, today, zone)
    fields = _fields(request)
    symbols = request.symbols
    prices = _prices(symbols, base, end, fields, get, today)
    try:
        raw = (
            _raw_closes(symbols, base, fields, get, zone)
            if request.basis == "QUANTITY"
            else {}
        )
        kept = _side(request.before, request.basis, raw, prices)
        changed = _side(request.after, request.basis, raw, prices)
    except DecimalException:
        raise CalculationFailed from None
    net = (
        (changed["baseValue"] - kept["baseValue"]).quantize(CENT, ROUND_HALF_UP)
        if request.basis == "QUANTITY"
        else None
    )
    return {
        "basis": request.basis,
        "baseDate": prices.days[0].isoformat(),
        "endDate": prices.days[-1].isoformat(),
        "endReason": reason,
        "tradingDays": len(prices.days),
        "returnDays": len(prices.days) - 1,
        "kept": kept["result"],
        "changed": changed["result"],
        "difference": difference(changed["metrics"], kept["metrics"]),
        "netTrade": net,
        "values": [
            {"date": day.isoformat(), "kept": a, "changed": b}
            for day, a, b in zip(
                prices.days, kept["index"], changed["index"], strict=True
            )
        ],
    }


def _window(
    request: Request,
    get: Callable[[str, dict[str, Any]], str],
    today: date,
    zone: ZoneInfo,
) -> tuple[date, date, str]:
    """The session of the last close at or before the change and the session that ends the comparison."""
    latest_allowed = today - timedelta(days=1)
    start = request.changed_at.astimezone(zone).date() - timedelta(
        days=CALENDAR_LOOKBACK_DAYS
    )
    sessions = _sessions(get, start, latest_allowed, zone)
    known = [day for day, closed in sessions if closed <= request.changed_at]
    if not known:
        raise _shortage("변경 시점 이전의 기준 종가를 찾을 수 없습니다.")
    base = known[-1]
    completed = [day for day, _ in sessions]
    end = completed[-1]
    reason = "LATEST"
    if request.until is not None:
        before_next = [day for day, closed in sessions if closed <= request.until]
        if before_next:
            end = before_next[-1]
            reason = "NEXT_CHANGE"
    if end <= base:
        raise _shortage("변경 이후 완료된 거래일이 없어 비교할 수 없습니다.")
    return base, end, reason


def _sessions(
    get: Callable[[str, dict[str, Any]], str], start: date, end: date, zone: ZoneInfo
) -> list[tuple[date, datetime]]:
    if end < start:
        return []
    try:
        _, calendar = fetch_calendar(get, start, end)
        if not isinstance(calendar, list):
            raise DataError("Trading calendar: expected a list of sessions")
        sessions: dict[date, datetime] = {}
        for entry in calendar:
            day = date.fromisoformat(entry["date"])
            close = time.fromisoformat(entry.get("close") or DEFAULT_CLOSE.isoformat())
            if not start <= day <= end:
                raise DataError("Trading calendar: session outside the requested range")
            sessions[day] = datetime.combine(day, close, zone)
    except (KeyError, TypeError, ValueError):
        raise DataSourceUnavailable("Trading calendar: invalid session") from None
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None
    return sorted(sessions.items())


def _fields(request: Request) -> dict[str, str]:
    """The request field to name for each symbol that has no price."""
    fields: dict[str, str] = {}
    for name, positions in (("before", request.before), ("after", request.after)):
        for index, position in enumerate(positions):
            fields.setdefault(position.symbol, f"{name}[{index}].symbol")
    return fields


def _prices(
    symbols: Sequence[str],
    base: date,
    end: date,
    fields: Mapping[str, str],
    get: Callable[[str, dict[str, Any]], str],
    today: date,
) -> Prices:
    period: ConfirmedPeriod = {
        "startDate": base.isoformat(),
        "endDate": end.isoformat(),
    }
    days: list[date] | None = None
    closes: dict[str, list[Decimal]] = {}
    shortages: list[ConditionError] = []
    for first in range(0, len(symbols), MAX_POSITIONS):
        chunk = list(symbols[first : first + MAX_POSITIONS])
        try:
            prices = load_prices(chunk, period, fields, get, today)
        except InsufficientData as shortage:
            if any(error.field == "period" for error in shortage.errors):
                raise
            shortages.extend(shortage.errors)
            continue
        days = days or prices.days
        closes.update(prices.closes)
    if shortages:
        raise InsufficientData(shortages)
    assert days is not None
    return Prices(days, closes)


def _raw_closes(
    symbols: Sequence[str],
    base: date,
    fields: Mapping[str, str],
    get: Callable[[str, dict[str, Any]], str],
    zone: ZoneInfo,
) -> dict[str, Decimal]:
    """Unadjusted closes of the base session: what the held units were worth then."""
    result: dict[str, Decimal] = {}
    try:
        for first in range(0, len(symbols), MAX_POSITIONS):
            chunk = tuple(symbols[first : first + MAX_POSITIONS])
            values, _ = collect_mode(
                get,
                Query(chunk, base, base),
                zone,
                "raw",
                {(symbol, base) for symbol in chunk},
                require_complete=False,
            )
            for symbol in chunk:
                if (symbol, base) in values:
                    result[symbol] = Decimal(values[symbol, base][CLOSE_COLUMN])
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None
    missing = [
        ConditionError(
            fields[symbol],
            f"{symbol}: {base} 종가가 없어 변경 시점의 비중을 정할 수 없습니다.",
        )
        for symbol in symbols
        if symbol not in result
    ]
    if missing:
        raise InsufficientData(missing)
    return result


def _side(
    positions: Sequence[Position],
    basis: str,
    raw: Mapping[str, Decimal],
    prices: Prices,
) -> dict[str, Any]:
    """Weights at the base session, then the buy-and-hold value index of them over every session."""
    values = {
        item.symbol: item.amount * raw[item.symbol]
        if basis == "QUANTITY"
        else item.amount
        for item in positions
    }
    total = sum(values.values(), Decimal(0))
    weights = {symbol: value / total for symbol, value in values.items()}
    index = [
        sum(
            (
                weight * prices.closes[symbol][day] / prices.closes[symbol][0]
                for symbol, weight in weights.items()
            ),
            Decimal(0),
        )
        for day in range(len(prices.days))
    ]
    returns = daily_returns(index)
    dates = [day.isoformat() for day in prices.days]
    metrics: ComparisonMetrics = {
        "cumulativeReturn": float(cumulative_return(returns)),
        "annualizedVolatility": sample_stdev(returns) * sqrt(TRADING_DAYS_PER_YEAR),
        "maxDrawdown": max_drawdown(returns, dates),
    }
    if not (
        isfinite(metrics["cumulativeReturn"])
        and isfinite(metrics["annualizedVolatility"])
    ):
        raise CalculationFailed
    base_value = total if basis == "QUANTITY" else None
    return {
        "metrics": metrics,
        "index": [
            (value * 100).quantize(INDEX_PLACES, ROUND_HALF_UP) for value in index
        ],
        "baseValue": base_value,
        "result": {
            "positions": [
                {
                    "symbol": symbol,
                    "weightPercent": (weight * 100).quantize(CENT, ROUND_HALF_UP),
                }
                for symbol, weight in sorted(
                    weights.items(), key=lambda item: (-item[1], item[0])
                )
            ],
            "baseValue": None
            if base_value is None
            else base_value.quantize(CENT, ROUND_HALF_UP),
            "endValue": None
            if base_value is None
            else (base_value * index[-1]).quantize(CENT, ROUND_HALF_UP),
            "profitLoss": None
            if base_value is None
            else (base_value * (index[-1] - 1)).quantize(CENT, ROUND_HALF_UP),
            "metrics": metrics,
        },
    }


def _shortage(message: str) -> InsufficientData:
    return InsufficientData([ConditionError("period", message)])
