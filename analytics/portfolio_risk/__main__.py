"""Command-line entry point: analyze one portfolio with live Alpaca IEX daily closes."""

import argparse
from datetime import date
from decimal import Decimal, InvalidOperation
import json
import sys
from zoneinfo import ZoneInfoNotFoundError

from conditions.portfolio import InvalidConditions, resolve_conditions
from market_data.alpaca import Alpaca, DataError

from .service import DataSourceUnavailable, InsufficientData, analyze_portfolio, new_york_today


def main(argv=None):
    parser = argparse.ArgumentParser(description="Analyze portfolio risk and return from Alpaca IEX daily closes.")
    parser.add_argument("--symbols", nargs="+", required=True)
    parser.add_argument("--weights", nargs="+", help="Percent per symbol, in symbol order. Default: equal weights.")
    parser.add_argument("--sectors", nargs="*", default=[], metavar="SYMBOL=SECTOR")
    parser.add_argument("--start", required=True, help="YYYY-MM-DD")
    parser.add_argument("--end", required=True, help="YYYY-MM-DD (UTC today or earlier)")
    args = parser.parse_args(argv)
    try:
        weights = (
            {"mode": "AUTO"}
            if args.weights is None
            else {
                "mode": "MANUAL",
                "allocations": [
                    {"symbol": symbol, "weightPercent": Decimal(weight)}
                    for symbol, weight in zip(args.symbols, args.weights)
                ],
            }
        )
        sectors = dict(item.split("=", 1) for item in args.sectors)
        conditions = resolve_conditions(
            {
                "symbols": args.symbols,
                "period": {"startDate": args.start, "endDate": args.end},
                "riskTarget": "MAX_DRAWDOWN",
                "weights": weights,
            },
            date.today(),
        )
        result = analyze_portfolio(conditions, sectors, Alpaca.from_local_settings().get, new_york_today())
    except InsufficientData as error:
        print(f"Insufficient data: {error}", file=sys.stderr)
        return 1
    except (DataSourceUnavailable, DataError, OSError) as error:
        print(f"Analysis unavailable: {error}", file=sys.stderr)
        return 1
    except ZoneInfoNotFoundError:
        print("Install tzdata to provide the America/New_York time zone.", file=sys.stderr)
        return 1
    except InvalidConditions as error:
        for item in error.errors:
            print(f"{item.field}: {item.message}", file=sys.stderr)
        return 2
    except (ValueError, InvalidOperation) as error:
        print(f"Invalid arguments: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2, default=_number))
    return 0


def _number(value):
    if isinstance(value, Decimal):
        return float(value)
    raise TypeError(type(value).__name__)


if __name__ == "__main__":
    sys.exit(main())
