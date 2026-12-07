"""Serve the local analysis API: a deterministic price-metrics example and portfolio condition checks."""

from argparse import ArgumentParser
from http.server import ThreadingHTTPServer

from analysis_service.http import AnalysisDemoHandler


def main() -> None:
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()
    with ThreadingHTTPServer((args.host, 8001), AnalysisDemoHandler) as server:
        server.serve_forever()


if __name__ == "__main__":
    main()
