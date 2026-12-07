"""Command-line entry point: compare portfolios from a request file with live Alpaca IEX daily closes."""

import argparse
from datetime import date
from decimal import Decimal
import json
import sys
from zoneinfo import ZoneInfoNotFoundError

from conditions.portfolio import InvalidConditions, resolve_conditions
from market_data.alpaca import Alpaca, DataError
from portfolio_risk.service import (
    DataSourceUnavailable,
    InsufficientData,
    new_york_today,
)

from .scenarios import parse_scenarios
from .service import compare_portfolios


def main(argv=None):
    parser = argparse.ArgumentParser(
        description="Compare a portfolio with cash, weight, candidate and custom alternatives."
    )
    parser.add_argument(
        "--request",
        required=True,
        help="JSON file with the body of POST /portfolio-comparison (conditions plus scenarios).",
    )
    args = parser.parse_args(argv)
    try:
        with open(args.request, encoding="utf-8") as file:
            request = json.load(file, parse_float=Decimal)
        conditions = resolve_conditions(request, date.today())
        scenarios = parse_scenarios(request.get("scenarios"), conditions)
        result = compare_portfolios(
            conditions, scenarios, Alpaca.from_local_settings().get, new_york_today()
        )
    except InsufficientData as error:
        print(f"Insufficient data: {error}", file=sys.stderr)
        return 1
    except (DataSourceUnavailable, DataError, OSError) as error:
        print(f"Comparison unavailable: {error}", file=sys.stderr)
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
    except (ValueError, AttributeError) as error:
        print(f"Invalid request file: {error}", file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2, default=_number))
    return 0


def _number(value):
    if isinstance(value, Decimal):
        return float(value)
    raise TypeError(type(value).__name__)


if __name__ == "__main__":
    sys.exit(main())
