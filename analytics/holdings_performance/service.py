"""Read the latest completed closes in memory and value holdings with them."""

from collections.abc import Callable, Sequence
from datetime import date, timedelta
from decimal import Decimal
from typing import Any
from zoneinfo import ZoneInfo

from market_data.alpaca import DataError, fetch_calendar
from market_data.pipeline import Query, collect_mode
from portfolio_risk.service import MARKET_ZONE, CLOSE_COLUMN, DataSourceUnavailable

from .request import ValuationRequest
from .valuation import Quote, value_portfolios

LOOKBACK_DAYS = 14
# The calendar is read a few days wider, so the valuation day is found even after a long weekend or holidays.
CALENDAR_DAYS = 24
SYMBOLS_PER_REQUEST = 50


def value_holdings(
    request: ValuationRequest,
    get: Callable[[str, dict[str, Any]], str],
    today: date,
) -> dict[str, Any]:
    """Value at the newest close of each symbol within the last two weeks; `today` is excluded.

    A symbol without any bar in that window stays unpriced; nothing is carried over from older data.
    """
    symbols = sorted({h.symbol for p in request.portfolios for h in p.holdings})
    as_of, quotes = latest_closes(symbols, get, today)
    return value_portfolios(request.portfolios, request.sectors, quotes, as_of)


def latest_closes(
    symbols: Sequence[str], get: Callable[[str, dict[str, Any]], str], today: date
) -> tuple[date, dict[str, Quote]]:
    end = today - timedelta(days=1)
    wide_start = end - timedelta(days=CALENDAR_DAYS)
    zone = ZoneInfo(MARKET_ZONE)
    try:
        _, calendar = fetch_calendar(get, wide_start, end)
        if not isinstance(calendar, list):
            raise DataError("Trading calendar: expected a list of sessions")
        try:
            sessions = sorted({date.fromisoformat(entry["date"]) for entry in calendar})
        except (KeyError, TypeError, ValueError):
            raise DataError("Trading calendar: invalid session date") from None
        if not sessions or any(not wide_start <= day <= end for day in sessions):
            raise DataError("Trading calendar: empty or outside the requested range")
        # Two weeks back from the valuation day itself, not from the date of the request.
        start = sessions[-1] - timedelta(days=LOOKBACK_DAYS)
        sessions = [day for day in sessions if day >= start]
        quotes: dict[str, Quote] = {}
        for first in range(0, len(symbols), SYMBOLS_PER_REQUEST):
            chunk = tuple(symbols[first : first + SYMBOLS_PER_REQUEST])
            expected = {(symbol, day) for symbol in chunk for day in sessions}
            values, _ = collect_mode(
                get,
                Query(chunk, start, end),
                zone,
                "raw",
                expected,
                require_complete=False,
            )
            for symbol in chunk:
                days = [day for day in sessions if (symbol, day) in values]
                if days:
                    quotes[symbol] = Quote(
                        days[-1], Decimal(values[symbol, days[-1]][CLOSE_COLUMN])
                    )
    except DataError as error:
        raise DataSourceUnavailable(str(error)) from None
    return sessions[-1], quotes
