"""Synthetic response fixtures served over a real, loopback HTTP connection."""

from contextlib import contextmanager
from datetime import date, timedelta
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from threading import Thread
from urllib.parse import parse_qs, urlsplit


MARKET_DAYS = ("2024-06-07", "2024-06-10")
DOWNSIDE_DAYS = ("2025-12-29", "2025-12-31", "2026-01-02", "2026-01-05")
HOLDING_PERIOD_DAYS = ("2024-12-30", "2024-12-31", *DOWNSIDE_DAYS[:2], "2026-01-02", "2026-11-24")
HOLIDAYS = {
    "2024-01-01", "2024-01-15", "2024-02-19", "2024-03-29", "2024-05-27",
    "2024-06-19", "2024-07-04", "2024-09-02", "2024-11-28", "2024-12-25",
}
FIXTURE_KEY = "quantpilot-synthetic-key"
FIXTURE_SECRET = "quantpilot-synthetic-secret"


def forecast_days():
    first = date(2024, 1, 1)
    days = [first + timedelta(days=i) for i in range(366)]
    return tuple(
        day.isoformat() for day in days if day.weekday() < 5 and day.isoformat() not in HOLIDAYS
    ) + ("2025-01-02", "2025-01-03")


class Provider:
    def __init__(self, dataset):
        self.dataset = dataset
        self.days = {
            "market": MARKET_DAYS, "forecast": forecast_days(), "downside": DOWNSIDE_DAYS,
            "holding_period": HOLDING_PERIOD_DAYS,
        }[dataset]
        self.calls = []
        self.fail_second_page = False
        self.extra_day = False
        self.change_future = False

    def bar(self, symbol, day, mode):
        close = Decimal(100)
        if self.dataset == "market" and symbol == "NVDA" and day == MARKET_DAYS[1]:
            close = Decimal(110)
        if self.dataset == "forecast" and day == "2025-01-03" and self.change_future:
            close = Decimal(999)
        if self.dataset == "downside":
            prices = ("100", "90", "81", "72.9") if symbol == "NVDA" else (
                ("100", "100", "90", "81") if self.change_future else ("100", "100", "110", "121")
            )
            close = Decimal(prices[self.days.index(day)])
        if self.dataset == "holding_period":
            prices = ("100", "90", "81", "72.9", "65.61", "59.049") if symbol == "SPY" else (
                ("100", "110", "121", "133.1", "60", "30") if self.change_future else
                ("100", "110", "121", "133.1", "146.41", "161.051")
            )
            close = Decimal(prices[self.days.index(day)])

        volume = 1000
        if symbol == "NVDA" and day < "2024-06-10" and mode == "raw":
            close *= 10
            volume //= 10
        price = int(close) if close == close.to_integral_value() else float(close)
        # UTC differs from the New York trading date at this boundary.
        timestamp = (date.fromisoformat(day) + timedelta(days=1)).isoformat() + "T00:00:00Z"
        return {"t": timestamp, "o": price, "h": price, "l": price, "c": price, "v": volume}

    def response(self, path, query):
        start, end = (query[key].split("T")[0] for key in ("start", "end"))
        days = [day for day in self.days if start <= day <= end]
        if path == "/v2/calendar" and query.get("date_type") == "TRADING":
            return 200, [{"date": day, "open": "09:30", "close": "16:00"} for day in days]
        mode = query.get("adjustment")
        if path != "/v2/stocks/bars" or mode not in {"raw", "split"} or any(
            query.get(key) != value for key, value in
            {"timeframe": "1Day", "currency": "USD", "feed": "iex", "asof": "-", "sort": "asc"}.items()
        ):
            return 400, {"message": "Unexpected fixture request"}
        token = query.get("page_token")
        if token not in (None, "page-two"):
            return 400, {"message": "Unexpected fixture token"}
        if self.fail_second_page and mode == "split" and token:
            return 503, {"message": "Synthetic provider outage"}
        # Repeat the first page's final row identically on the second page.
        boundary = max(1, len(days) // 2)
        page_days = days[boundary - 1:] if token else days[:boundary]
        if token and self.extra_day:
            page_days += [self.days[-1]]
        symbols = query["symbols"].split(",")
        bars = {symbol: [self.bar(symbol, day, mode) for day in page_days] for symbol in symbols}
        return 200, {"bars": bars, "next_page_token": None if token else "page-two"}

    @contextmanager
    def serve(self):
        provider = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                parts = urlsplit(self.path)
                query = {name: values[0] for name, values in parse_qs(parts.query).items()}
                if (self.headers.get("APCA-API-KEY-ID"), self.headers.get("APCA-API-SECRET-KEY")) != (
                    FIXTURE_KEY, FIXTURE_SECRET
                ):
                    status, payload = 401, {"message": "Synthetic credentials required"}
                else:
                    try:
                        status, payload = provider.response(parts.path, query)
                    except (KeyError, ValueError):
                        status, payload = 400, {"message": "Invalid fixture query"}
                provider.calls.append((parts.path, query, status))
                body = json.dumps(payload).encode("utf-8")
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, *_):
                pass

        with HTTPServer(("127.0.0.1", 0), Handler) as server:
            thread = Thread(target=server.serve_forever, kwargs={"poll_interval": 0.05})
            thread.start()
            try:
                yield server.server_port
            finally:
                server.shutdown()
                thread.join()
