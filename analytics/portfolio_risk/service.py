"""Fetch split-adjusted daily closes in memory and analyze a confirmed portfolio."""

from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from decimal import Decimal
from typing import Any
from zoneinfo import ZoneInfo

from conditions.portfolio import ConditionError, ConfirmedConditions, ConfirmedPeriod
from market_data.alpaca import Alpaca, DataError, fetch_calendar
from market_data.pipeline import Query, collect_mode

from .metrics import Holding, analyze

MARKET_ZONE = "America/New_York"
MINIMUM_RETURN_DAYS = 20
CLOSE_COLUMN = 3  # open, high, low, close, volume


class InsufficientData(Exception):
    """A requested trading day has no price, so the metrics would need invented data."""

    def __init__(self, errors: list[ConditionError]) -> None:
        super().__init__("; ".join(f"{error.field}: {error.message}" for error in errors))
        self.errors = tuple(errors)


class DataSourceUnavailable(Exception):
    """The price provider could not give a complete, valid answer."""


def new_york_today() -> date:
    return datetime.now(ZoneInfo(MARKET_ZONE)).date()


@dataclass(frozen=True)
class Prices:
    """Completed sessions of the period and one split-adjusted close per symbol and session."""

    days: list[date]
    closes: dict[str, list[Decimal]]


def load_prices(
    symbols: Sequence[str],
    period: ConfirmedPeriod,
    fields: Mapping[str, str],
    get: Callable[[str, dict[str, Any]], str],
    today: date,
) -> Prices:
    """Closes for completed New York sessions of the period; `today` is excluded.

    A symbol missing any session is a shortage reported on `fields[symbol]`; nothing is filled in.
    """
    start = date.fromisoformat(period["startDate"])
    end = min(date.fromisoformat(period["endDate"]), today - timedelta(days=1))
    if end < start:
        raise _period_shortage("분석 기간에 완료된 거래일이 없습니다.")
    zone = ZoneInfo(MARKET_ZONE)
    try:
        query = Query(tuple(symbols), start, end)
        _, calendar = fetch_calendar(get, start, end)
        days = _sessions(calendar, start, end)
        if len(days) <= MINIMUM_RETURN_DAYS:
            raise _period_shortage(
                f"분석에는 완료된 거래일이 {MINIMUM_RETURN_DAYS + 1}일 이상 필요하지만 "
                f"{len(days)}일뿐입니다."
            )
        expected = {(symbol, day) for symbol in symbols for day in days}
        values, _ = collect_mode(get, query, zone, "split", expected, require_complete=False)
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None

    shortages = []
    for symbol in symbols:
        missing = [day for day in days if (symbol, day) not in values]
        if missing:
            shortages.append(
                ConditionError(
                    fields[symbol],
                    f"{symbol}: {missing[0]} 포함 {len(missing)}개 거래일의 가격이 없어 분석할 수 없습니다.",
                )
            )
    if shortages:
        raise InsufficientData(shortages)
    return Prices(
        days,
        {
            symbol: [Decimal(values[symbol, day][CLOSE_COLUMN]) for day in days]
            for symbol in symbols
        },
    )


def analyze_portfolio(
    conditions: ConfirmedConditions,
    sectors: Mapping[str, str],
    get: Callable[[str, dict[str, Any]], str],
    today: date,
) -> dict[str, Any]:
    """Metrics for completed New York sessions of the period; `today` is excluded."""
    symbols = conditions["symbols"]
    prices = load_prices(
        symbols,
        conditions["period"],
        {symbol: f"symbols[{index}]" for index, symbol in enumerate(symbols)},
        get,
        today,
    )
    holdings = [
        Holding(
            symbol=allocation["symbol"],
            weight_percent=allocation["weightPercent"],
            sector=sectors.get(allocation["symbol"], ""),
            closes=prices.closes[allocation["symbol"]],
        )
        for allocation in conditions["weights"]["allocations"]
    ]
    return {
        "conditions": conditions,
        "dataPeriod": data_period(prices.days),
        **analyze(holdings, [day.isoformat() for day in prices.days]),
    }


def data_period(days: Sequence[date]) -> dict[str, Any]:
    return {
        "startDate": days[0].isoformat(),
        "endDate": days[-1].isoformat(),
        "tradingDays": len(days),
        "returnDays": len(days) - 1,
    }


def _period_shortage(message: str) -> InsufficientData:
    return InsufficientData([ConditionError("period", message)])


def _sessions(calendar: object, start: date, end: date) -> list[date]:
    if not isinstance(calendar, list):
        raise DataError("Trading calendar: expected a list of sessions")
    try:
        days = {date.fromisoformat(entry["date"]) for entry in calendar}
    except (KeyError, TypeError, ValueError):
        raise DataError("Trading calendar: invalid session date") from None
    if any(not start <= day <= end for day in days):
        raise DataError("Trading calendar: session outside the requested range")
    return sorted(days)


def provider_getter() -> Callable[[str, dict[str, Any]], str]:
    """The live Alpaca reader; missing credentials mean the provider is unavailable."""
    try:
        return Alpaca.from_local_settings().get
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None
