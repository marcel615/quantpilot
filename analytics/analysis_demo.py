"""Serve the local analysis API: a deterministic price-metrics example and portfolio condition checks."""

from argparse import ArgumentParser
from datetime import date, datetime, UTC
from decimal import Decimal
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json

from conditions.portfolio import InvalidConditions, resolve_conditions
from downside.experiment import price_metrics

MAX_BODY_BYTES = 64 * 1024


class AnalysisDemoHandler(BaseHTTPRequestHandler):
    timeout = 10  # seconds a client may stall while sending a request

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
        self.send_json(HTTPStatus.OK, {
            "cumulativeReturn": metrics["cumulative_return"],
            "maximumDrawdown": metrics["maximum_drawdown"],
        })

    def do_POST(self):
        if self.path != "/portfolio-conditions":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        try:
            length = int(self.headers.get("Content-Length", ""))
        except ValueError:
            length = -1
        if not 0 < length <= MAX_BODY_BYTES:
            self.send_json(HTTPStatus.BAD_REQUEST, request_error("요청 본문의 크기가 올바르지 않습니다."))
            return
        try:
            payload = json.loads(self.rfile.read(length), parse_float=Decimal)
        except (ValueError, RecursionError, OSError):
            self.send_json(HTTPStatus.BAD_REQUEST, request_error("요청 본문이 올바른 JSON이 아닙니다."))
            return
        try:
            self.send_json(HTTPStatus.OK, resolve_conditions(payload, datetime.now(UTC).date()))
        except InvalidConditions as invalid:
            errors = [{"field": error.field, "message": error.message} for error in invalid.errors]
            self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, {"errors": errors})

    def send_json(self, status, payload):
        body = json.dumps(payload, default=_decimal_number).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def request_error(message):
    return {"errors": [{"field": "body", "message": message}]}


def _decimal_number(value):
    if isinstance(value, Decimal):
        return float(value)
    raise TypeError(f"Unsupported JSON value: {type(value).__name__}")


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()
    with ThreadingHTTPServer((args.host, 8001), AnalysisDemoHandler) as server:
        server.serve_forever()
