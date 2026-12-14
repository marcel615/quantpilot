"""Command-line entry point: value holdings from a request file with live Alpaca IEX closes."""

import argparse
from decimal import Decimal
import json
import sys
from zoneinfo import ZoneInfoNotFoundError

from conditions.portfolio import InvalidConditions
from market_data.alpaca import DataError
from portfolio_risk.service import (
    DataSourceUnavailable,
    new_york_today,
    provider_getter,
)

from .request import parse_request
from .service import value_holdings


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Value holdings at the latest completed close and report their unrealized performance."
    )
    parser.add_argument(
        "--request",
        required=True,
        help="JSON file with the body of POST /holdings-valuation (portfolios and sectors).",
    )
    args = parser.parse_args(argv)
    try:
        with open(args.request, encoding="utf-8") as file:
            request = parse_request(json.load(file, parse_float=Decimal))
        result = value_holdings(request, provider_getter(), new_york_today())
    except (DataSourceUnavailable, DataError, OSError) as error:
        print(f"Valuation unavailable: {error}", file=sys.stderr)
        return 1
    except ZoneInfoNotFoundError:
        print(
            "Install tzdata to provide the America/New_York time zone.", file=sys.stderr
        )
        return 1
    except InvalidConditions as error:
        for item in error.errors:
            print(f"{item.field}: {item.message}", file=sys.stderr)
        return 2
    except ValueError as error:
        print(f"Invalid request file: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2, default=_number))
    return 0


def _number(value: object) -> float:
    if isinstance(value, Decimal):
        return float(value)
    raise TypeError(type(value).__name__)


if __name__ == "__main__":
    sys.exit(main())
