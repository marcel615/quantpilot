"""Serve the local analysis API: a deterministic price-metrics example and portfolio condition checks."""

from collections.abc import Sequence
from datetime import UTC, date, datetime
from decimal import Decimal
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler
import json
from typing import Any, Callable

from conditions.portfolio import ConditionError, InvalidConditions, resolve_conditions
from holdings_performance.request import parse_request
from holdings_performance.service import value_holdings
from portfolio_comparison.scenarios import parse_scenarios
from portfolio_comparison.service import compare_portfolios
from portfolio_recommendations.service import recommend
from portfolio_risk.service import (
    DataSourceUnavailable,
    InsufficientData,
    analyze_portfolio,
    new_york_today,
    provider_getter,
)
from .demo import synthetic_price_metrics

MAX_BODY_BYTES = 64 * 1024
POST_PATHS = (
    "/portfolio-conditions",
    "/portfolio-risk",
    "/portfolio-comparison",
    "/portfolio-recommendations",
    "/holdings-valuation",
)


class AnalysisDemoHandler(BaseHTTPRequestHandler):
    timeout = 10  # seconds a client may stall while sending a request

    def do_GET(self) -> None:
        if self.path != "/analysis-demo":
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        self.send_json(HTTPStatus.OK, synthetic_price_metrics())

    def price_reader(self) -> Callable[[str, dict[str, Any]], str]:
        """The price provider; tests override it so no live provider is needed."""
        return provider_getter()

    def do_POST(self) -> None:
        if self.path not in POST_PATHS:
            self.send_error(HTTPStatus.NOT_FOUND)
            return

        payload = self.read_json_body()
        if payload is None:
            return
        today = datetime.now(UTC).date()
        try:
            if self.path == "/portfolio-conditions":
                self.send_json(HTTPStatus.OK, resolve_conditions(payload, today))
            elif self.path == "/portfolio-risk":
                self.analyze_risk(payload, today)
            elif self.path == "/holdings-valuation":
                request = parse_request(payload)
                self.send_priced(
                    lambda: value_holdings(
                        request, self.price_reader(), new_york_today()
                    )
                )
            elif self.path == "/portfolio-recommendations":
                conditions = resolve_conditions(payload, today)
                self.send_priced(
                    lambda: recommend(conditions, self.price_reader(), new_york_today())
                )
            else:
                self.compare(payload, today)
        except InvalidConditions as invalid:
            self.send_errors(HTTPStatus.UNPROCESSABLE_ENTITY, invalid.errors)

    def analyze_risk(self, payload: object, today: date) -> None:
        request = payload if isinstance(payload, dict) else {}
        conditions = resolve_conditions(request, today)
        sectors = request.get("sectors", {})
        if not isinstance(sectors, dict) or not all(
            isinstance(symbol, str) and isinstance(sector, str)
            for symbol, sector in sectors.items()
        ):
            raise InvalidConditions(
                [
                    ConditionError(
                        "sectors", "종목별 업종은 티커와 업종 이름의 쌍이어야 합니다."
                    )
                ]
            )
        self.send_priced(
            lambda: analyze_portfolio(
                conditions, sectors, self.price_reader(), new_york_today()
            )
        )

    def compare(self, payload: object, today: date) -> None:
        request = payload if isinstance(payload, dict) else {}
        conditions = resolve_conditions(request, today)
        scenarios = parse_scenarios(request.get("scenarios"), conditions)
        self.send_priced(
            lambda: compare_portfolios(
                conditions, scenarios, self.price_reader(), new_york_today()
            )
        )

    def send_priced(self, compute: Callable[[], dict[str, Any]]) -> None:
        """Answer with a calculation that reads prices: 409 for missing prices, 503 without the provider."""
        try:
            result = compute()
        except InsufficientData as shortage:
            self.send_errors(HTTPStatus.CONFLICT, shortage.errors)
        except DataSourceUnavailable:
            self.send_errors(
                HTTPStatus.SERVICE_UNAVAILABLE,
                [ConditionError("body", "시세 공급원을 사용할 수 없습니다.")],
            )
        else:
            self.send_json(HTTPStatus.OK, result)

    def read_json_body(self) -> object | None:
        """The parsed body, or None after answering a malformed one with HTTP 400."""
        try:
            length = int(self.headers.get("Content-Length", ""))
        except ValueError:
            length = -1
        if not 0 < length <= MAX_BODY_BYTES:
            self.send_json(
                HTTPStatus.BAD_REQUEST,
                request_error("요청 본문의 크기가 올바르지 않습니다."),
            )
            return None
        try:
            payload: object = json.loads(self.rfile.read(length), parse_float=Decimal)
        except (ValueError, RecursionError, OSError):
            self.send_json(
                HTTPStatus.BAD_REQUEST,
                request_error("요청 본문이 올바른 JSON이 아닙니다."),
            )
            return None
        return payload

    def send_errors(self, status: HTTPStatus, errors: Sequence[ConditionError]) -> None:
        self.send_json(
            status,
            {
                "errors": [
                    {"field": error.field, "message": error.message} for error in errors
                ]
            },
        )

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
