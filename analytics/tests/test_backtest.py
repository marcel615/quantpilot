from datetime import date
from decimal import Decimal
from http.server import ThreadingHTTPServer
import json
from threading import Thread
import unittest
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import InvalidConditions
from portfolio_backtest.request import parse_request
from portfolio_backtest.service import CalculationFailed, simulate
from portfolio_risk.service import Prices


class BacktestTests(unittest.TestCase):
    def setUp(self):
        self.prices = Prices(
            [date(2024, 1, 2), date(2024, 1, 3), date(2024, 2, 1), date(2024, 2, 2)],
            {"A": list(map(Decimal, [100, 200, 200, 100])), "B": [Decimal(100)] * 4},
        )
        self.payload = {
            "period": {"startDate": "2024-01-02", "endDate": "2024-02-02"},
            "strategies": [
                {
                    "name": "기준",
                    "allocations": [
                        {"symbol": "A", "weightPercent": 50},
                        {"symbol": "B", "weightPercent": 50},
                    ],
                    "initialInvestment": 100,
                    "monthlyContribution": 10,
                    "rebalance": "NONE",
                }
            ],
        }

    def result(self, cadence="NONE"):
        self.payload["strategies"][0]["rebalance"] = cadence
        request = parse_request(self.payload, date(2024, 2, 5))
        return simulate(request.strategies[0], self.prices)

    def test_flow_and_no_rebalance(self):
        result = self.result()
        self.assertEqual(
            [row["value"] for row in result["values"]],
            [
                Decimal("110.00"),
                Decimal("165.00"),
                Decimal("175.00"),
                Decimal("117.50"),
            ],
        )
        self.assertEqual(result["investedCapital"], Decimal("120"))
        self.assertEqual(result["profitLoss"], Decimal("-2.50"))
        self.assertAlmostEqual(result["timeWeightedReturn"], 1.5 * 117.5 / 175 - 1)
        self.assertAlmostEqual(result["maxDrawdown"], 1 - 117.5 / 175)

    def test_rebalance_occurs_at_new_month_close_after_deposit(self):
        self.assertEqual(self.result("MONTHLY")["finalValue"], Decimal("131.25"))
        self.assertEqual(self.result("QUARTERLY")["finalValue"], Decimal("117.50"))
        self.assertEqual(self.result("ANNUAL")["finalValue"], Decimal("117.50"))

    def test_a_future_price_does_not_change_earlier_values(self):
        previous = self.result("MONTHLY")["values"]
        self.prices.closes["A"][-1] = Decimal(900)
        changed = self.result("MONTHLY")["values"]
        self.assertEqual(previous[:-1], changed[:-1])
        self.assertNotEqual(previous[-1], changed[-1])

    def test_monthly_only_has_funds_on_the_first_close(self):
        self.payload["strategies"][0]["initialInvestment"] = 0
        result = self.result()
        self.assertEqual(result["values"][0]["value"], Decimal("10.00"))
        self.assertEqual(result["investedCapital"], Decimal("20.00"))

    def test_strategy_preserves_a_name_with_unicode_spaces_and_astral_characters(self):
        name = "\u00a0" + "\U0001f4c8" * 58 + "\u00a0"
        self.payload["strategies"][0]["name"] = name
        self.assertEqual(self.result()["name"], name)

    def test_rejects_bad_sum_and_future_end_before_fetch(self):
        self.payload["strategies"][0]["allocations"][0]["weightPercent"] = 40
        self.payload["period"]["endDate"] = "2024-02-06"
        with self.assertRaises(InvalidConditions) as caught:
            self.result()
        self.assertEqual(
            [error.field for error in caught.exception.errors],
            ["period.endDate", "strategies[0].allocations"],
        )

    def test_calculation_failure_is_a_numeric_failure_response_not_a_partial_report(
        self,
    ):
        class Handler(AnalysisDemoHandler):
            def price_reader(self):
                return lambda path, query: ""

        with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            thread = Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                request = Request(
                    f"http://127.0.0.1:{server.server_port}/portfolio-backtest",
                    data=json.dumps(self.payload).encode(),
                    headers={"Content-Type": "application/json"},
                )
                with (
                    patch(
                        "analysis_service.http.backtest", side_effect=CalculationFailed
                    ),
                    self.assertRaises(HTTPError) as caught,
                ):
                    urlopen(request, timeout=2)
                with caught.exception as response:
                    self.assertEqual(response.code, 500)
                    self.assertEqual(
                        json.load(response),
                        {
                            "errors": [
                                {
                                    "field": "body",
                                    "message": "백테스트 계산을 완료하지 못했습니다.",
                                }
                            ]
                        },
                    )
            finally:
                server.shutdown()
                thread.join(timeout=2)
