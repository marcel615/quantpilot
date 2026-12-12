"""Compare both fixed universes on the same 2025 SPY sessions without persisting bars."""

import hashlib
import json

from conditions.portfolio import resolve_conditions
from portfolio_risk.service import (
    DataSourceUnavailable,
    InsufficientData,
    load_prices,
    new_york_today,
    provider_getter,
)
from market_data.alpaca import DataError
from .selection import rank, screen
from .service import BASELINE, EXPANDED, _history, _window, _evaluate


def main() -> None:
    today = new_york_today()
    conditions = resolve_conditions(
        {
            "symbols": ["SPY"],
            "period": {"startDate": "2025-01-01", "endDate": "2025-12-31"},
            "riskTarget": "MAX_DRAWDOWN",
            "weights": {"mode": "AUTO", "minimumWeightPercent": 0},
        },
        today,
    )
    get = provider_getter()
    held = load_prices(["SPY"], conditions["period"], {"SPY": "symbols[0]"}, get, today)
    history = _history(get, set(EXPANDED) - {"SPY"}, held.days)
    cutoff = (len(held.days) - 1) * 4 // 5
    selection = _window(held, history, slice(None, cutoff + 1))
    validation = _window(held, history, slice(cutoff, None))
    digest = hashlib.sha256()
    for symbol, values in sorted(
        {
            **history,
            "SPY": dict(zip(held.days, held.closes["SPY"], strict=True)),
        }.items()
    ):
        for day, close in sorted(values.items()):
            digest.update(f"{symbol},{day},{close}\n".encode())
    print(
        "SPY",
        held.days[0],
        selection.days[-1],
        held.days[-1],
        len(selection.days) - 1,
        len(validation.days) - 1,
        digest.hexdigest(),
    )
    for pool in (BASELINE, EXPANDED):
        symbols = set(pool).difference(["SPY"]).intersection(selection.closes)
        options = screen(conditions, selection, symbols)
        picks = rank(options)
        after = _evaluate(conditions, validation, picks)
        print("size, available, qualified", len(pool), len(symbols), len(options))
        for item in after["scenarios"]:
            print(
                item["name"],
                item["positions"][-1]["symbol"],
                item["matchedCash"]["cashPercent"],
                json.dumps(item["versusMatchedCash"]),
            )


if __name__ == "__main__":
    try:
        main()
    except (DataError, DataSourceUnavailable, InsufficientData) as error:
        raise SystemExit(str(error)) from None
