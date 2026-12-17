"""Command-line entry point: compare a composition with the one it replaced, with live Alpaca IEX closes."""

import argparse
from datetime import UTC, datetime
from decimal import Decimal
import json
import sys
from zoneinfo import ZoneInfoNotFoundError

from conditions.portfolio import InvalidConditions
from market_data.alpaca import DataError
from portfolio_risk.service import (
    DataSourceUnavailable,
    InsufficientData,
    provider_getter,
)

from .request import parse_request
from .service import CalculationFailed, follow_up


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Compare the composition kept before a change with the changed one from the change onward."
    )
    parser.add_argument(
        "--request",
        required=True,
        help="JSON file with the body of POST /portfolio-followup (basis, before, after, changedAt, until).",
    )
    args = parser.parse_args(argv)
    now = datetime.now(UTC)
    try:
        with open(args.request, encoding="utf-8") as file:
            request = parse_request(json.load(file, parse_float=Decimal), now)
        result = follow_up(request, provider_getter(), now)
    except InsufficientData as error:
        for item in error.errors:
            print(f"{item.field}: {item.message}", file=sys.stderr)
        return 1
    except (DataSourceUnavailable, DataError, OSError, CalculationFailed) as error:
        print(f"Follow-up unavailable: {error}", file=sys.stderr)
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
