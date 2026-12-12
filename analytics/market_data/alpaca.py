"""Read Alpaca Paper calendar and IEX stock bars."""

from collections.abc import Callable
from datetime import date, datetime, time
from typing import Any
from decimal import Decimal
from http.client import HTTPException
import json
import os
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from dotenv import dotenv_values


class DataError(ValueError):
    """The request could not produce a complete, valid data set."""


CALENDAR_URL = "https://paper-api.alpaca.markets/v2/calendar"
BARS_URL = "https://data.alpaca.markets/v2/stocks/bars"


class Alpaca:
    @classmethod
    def from_local_settings(cls):
        names = ("APCA_API_KEY_ID", "APCA_API_SECRET_KEY")
        if any(name in os.environ for name in names):
            return cls(*(os.environ.get(name) for name in names), settings_location="the shell environment")

        analytics = Path(__file__).resolve().parents[1]
        for env_file, location in (
            (analytics / ".env", "analytics/.env"),
            (analytics.parent / ".env", "the project root .env"),
        ):
            values = dotenv_values(env_file, encoding="utf-8-sig", interpolate=False)
            credentials = tuple(values.get(name) for name in names)
            if any(credentials):
                return cls(*credentials, settings_location=location)
        return cls(None, None)

    def __init__(self, key, secret, *, settings_location="the project root .env"):
        if not key or not secret:
            raise DataError(f"Set APCA_API_KEY_ID and APCA_API_SECRET_KEY in {settings_location} for Alpaca Paper.")
        self.key = key
        self.secret = secret

    def get(self, url, params):
        request = Request(f"{url}?{urlencode(params)}")
        request.add_unredirected_header("APCA-API-KEY-ID", self.key)
        request.add_unredirected_header("APCA-API-SECRET-KEY", self.secret)
        try:
            with urlopen(request, timeout=30) as response:
                return response.read().decode("utf-8")
        except HTTPError as error:
            raise DataError(f"Alpaca HTTP {error.code}") from None
        except (HTTPException, URLError, OSError, UnicodeError):
            raise DataError("Unable to read the Alpaca response") from None


def read_json(body, context):
    try:
        return json.loads(body, parse_float=Decimal)
    except (ValueError, TypeError):
        raise DataError(f"{context}: invalid JSON") from None


def fetch_calendar(get: Callable[[str, dict[str, Any]], str], start: date, end: date) -> tuple[str, Any]:
    try:
        body = get(CALENDAR_URL, {"start": start, "end": end, "date_type": "TRADING"})
    except DataError as error:
        raise DataError(f"Trading calendar: {error}") from None
    return body, read_json(body, "Trading calendar")


def iter_bar_pages(get, symbols, start, end, market_zone, adjustment):
    params = {
        "symbols": ",".join(symbols),
        "start": datetime.combine(start, time.min, market_zone).isoformat(),
        "end": datetime.combine(end, time.max, market_zone).isoformat(),
        "timeframe": "1Day",
        "currency": "USD",
        "feed": "iex",
        "adjustment": adjustment,
        "asof": "-",
        "sort": "asc",
    }
    seen_tokens = set()
    page = 1
    while True:
        context = f"{','.join(symbols)} {start}..{end} {adjustment} page {page}"
        try:
            body = get(BARS_URL, params)
        except DataError as error:
            raise DataError(f"{context}: {error}") from None
        payload = read_json(body, context)
        if not isinstance(payload, dict) or not isinstance(payload.get("bars"), dict):
            raise DataError(f"{context}: invalid bars response")
        yield body, payload["bars"]
        token = payload.get("next_page_token")
        if token is None:
            return
        if not isinstance(token, str) or not token or token in seen_tokens:
            raise DataError(f"{context}: invalid or repeated page token")
        seen_tokens.add(token)
        params["page_token"] = token
        page += 1
