"""Serve the local analysis API: a deterministic price-metrics example and portfolio condition checks."""

from datetime import UTC, datetime
from decimal import Decimal
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler
import json

from conditions.portfolio import InvalidConditions, resolve_conditions
from .demo import synthetic_price_metrics

MAX_BODY_BYTES = 64 * 1024


class AnalysisDemoHandler(BaseHTTPRequestHandler):
    timeout = 10  # seconds a client may stall while sending a request

    def do_GET(self) -> None:
        if self.path != "/analysis-demo":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        self.send_json(HTTPStatus.OK, synthetic_price_metrics())

    def do_POST(self) -> None:
        if self.path != "/portfolio-conditions":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        try:
            length = int(self.headers.get("Content-Length", ""))
        except ValueError:
            length = -1
        if not 0 < length <= MAX_BODY_BYTES:
            self.send_json(
                HTTPStatus.BAD_REQUEST,
                request_error("요청 본문의 크기가 올바르지 않습니다."),
            )
            return
        try:
            payload: object = json.loads(self.rfile.read(length), parse_float=Decimal)
        except (ValueError, RecursionError, OSError):
            self.send_json(
                HTTPStatus.BAD_REQUEST,
                request_error("요청 본문이 올바른 JSON이 아닙니다."),
            )
            return
        try:
            self.send_json(
                HTTPStatus.OK, resolve_conditions(payload, datetime.now(UTC).date())
            )
        except InvalidConditions as invalid:
            errors = [
                {"field": error.field, "message": error.message}
                for error in invalid.errors
            ]
            self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, {"errors": errors})

    def send_json(self, status: HTTPStatus, payload: object) -> None:
        body = json.dumps(payload, default=_decimal_number).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def request_error(message: str) -> dict[str, list[dict[str, str]]]:
    return {"errors": [{"field": "body", "message": message}]}


def _decimal_number(value: object) -> float:
    if isinstance(value, Decimal):
        return float(value)
    raise TypeError(f"Unsupported JSON value: {type(value).__name__}")
