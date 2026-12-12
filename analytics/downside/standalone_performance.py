"""Measure each candidate's own historical price performance at a fixed cutoff."""

from datetime import date
from decimal import Decimal
from typing import Any

from .experiment import missing_dates, price_metrics


LOOKBACK_YEARS = (3, 5)


def years_before(day: date, years: int) -> date:
    # The configured lookbacks are odd, so February 29 maps to February 28.
    if (day.month, day.day) == (2, 29):
        return day.replace(year=day.year - years, day=28)
    return day.replace(year=day.year - years)


def evaluate_standalone(
    closes: dict[str, dict[date, Decimal]], days: list[date], end: date,
) -> dict[str, Any]:
    windows = {}
    for years in LOOKBACK_YEARS:
        start = years_before(end, years)
        sessions = [day for day in days if start <= day <= end]
        candidates = {}
        for symbol, prices in closes.items():
            missing = missing_dates(prices, sessions)
            available = len(sessions) >= 2 and not missing
            candidates[symbol] = {
                "status": "available" if available else "insufficient_data",
                "missing_dates": missing,
                "metrics": price_metrics(prices, sessions) if available else None,
            }
        windows[f"{years}y"] = {
            "requested_start": start.isoformat(),
            "first_session": sessions[0].isoformat() if sessions else None,
            "end": end.isoformat(),
            "expected_sessions": len(sessions),
            "candidates": candidates,
        }
    available_count = sum(
        candidate["status"] == "available"
        for window in windows.values() for candidate in window["candidates"].values()
    )
    status = "insufficient_data"
    if available_count:
        status = "ok" if available_count == len(closes) * len(windows) else "partial_data"
    return {"status": status, "windows": windows}
