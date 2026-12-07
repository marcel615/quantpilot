"""Validate the reference IEX collection used by both CLI entry points."""

from decimal import Decimal

from .alpaca import DataError
from .pipeline import Result


def check_sample(result: Result) -> None:
    rows = {(symbol, day): values for symbol, day, _, *values in result.rows}
    if len(rows) != 504:
        raise DataError(f"2024 IEX acceptance: expected 504 rows, got {len(rows)}")
    for symbol in ("NVDA", "SPY"):
        days = sorted(day for ticker, day in rows if ticker == symbol)
        if len(days) != 252 or (days[0], days[-1]) != ("2024-01-02", "2024-12-31"):
            raise DataError(
                f"{symbol}: acceptance requires 252 sessions with 2024 boundaries"
            )
    before = list(map(Decimal, rows["NVDA", "2024-06-07"]))
    after = list(map(Decimal, rows["NVDA", "2024-06-10"]))
    if not Decimal("9.999") <= before[3] / before[8] <= Decimal("10.001"):
        raise DataError("NVDA 2024-06-07: unexpected close ratio")
    if before[9] != before[4] * 10 or after[8:10] != after[3:5]:
        raise DataError("NVDA: unexpected volume or post-split price/volume")
