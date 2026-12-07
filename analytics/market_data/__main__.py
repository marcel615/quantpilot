"""Command-line entry point for historical market data."""

import argparse
from datetime import date
import sys
from zoneinfo import ZoneInfoNotFoundError

from .alpaca import Alpaca, DataError
from .pipeline import Query, collect, publish
from .sample import check_sample


def main(argv=None):
    parser = argparse.ArgumentParser(description="Validate Alpaca Basic IEX daily prices.")
    parser.add_argument("--symbols", nargs="+", required=True)
    parser.add_argument("--start", type=date.fromisoformat, required=True)
    parser.add_argument("--end", type=date.fromisoformat, required=True)
    parser.add_argument("--save", action="store_true",
                        help="Save files after confirming the account permits retention.")
    parser.add_argument("--check-2024-sample", action="store_true",
                        help="Check the NVDA/SPY 2024 acceptance sample.")
    args = parser.parse_args(argv)
    try:
        query = Query(tuple(args.symbols), args.start, args.end)
        if args.check_2024_sample and query != Query(
            ("NVDA", "SPY"), date(2024, 1, 1), date(2024, 12, 31)
        ):
            raise DataError("--check-2024-sample requires NVDA SPY and the full 2024 date range.")
        client = Alpaca.from_local_settings()
        result = collect(client.get, query)
        if args.check_2024_sample:
            check_sample(result)
        if args.save:
            directory = publish(query, result)
            print(f"Validated {len(result.rows)} rows and published {directory}")
        else:
            print(f"Validated {len(result.rows)} rows in memory")
    except ZoneInfoNotFoundError:
        print("Install tzdata to provide the America/New_York time zone.", file=sys.stderr)
        return 1
    except (DataError, OSError) as error:
        print(f"Collection failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
