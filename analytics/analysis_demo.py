"""Serve a deterministic price-metrics example for local integration checks."""

from argparse import ArgumentParser
from datetime import date
from decimal import Decimal
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json

from downside.experiment import price_metrics


class AnalysisDemoHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/analysis-demo":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        prices = {
            date(2026, 1, 5): Decimal("100"),
            date(2026, 1, 6): Decimal("120"),
            date(2026, 1, 7): Decimal("90"),
            date(2026, 1, 8): Decimal("110"),
        }
        metrics = price_metrics(prices, sorted(prices))
        body = json.dumps({
            "cumulativeReturn": metrics["cumulative_return"],
            "maximumDrawdown": metrics["maximum_drawdown"],
        }).encode("utf-8")
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()
    with ThreadingHTTPServer((args.host, 8001), AnalysisDemoHandler) as server:
        server.serve_forever()
