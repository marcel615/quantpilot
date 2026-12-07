from datetime import date
from decimal import Decimal
from http.server import ThreadingHTTPServer
import socket
from threading import Thread
from urllib.error import HTTPError
from urllib.request import Request, urlopen
import json
import unittest

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import InvalidConditions, equal_weights, resolve_conditions

TODAY = date(2026, 12, 6)


def payload(**changes):
    value = {
        "symbols": ["NVDA", "SPY", "BRK-B"],
        "period": {"startDate": "2023-12-06", "endDate": "2026-12-06"},
        "riskTarget": "MAX_DRAWDOWN",
        "weights": {"mode": "AUTO"},
    }
    value.update(changes)
    return value


def failures(value):
    with unittest.TestCase().assertRaises(InvalidConditions) as caught:
        resolve_conditions(value, TODAY)
    return {error.field: error.message for error in caught.exception.errors}


class ResolveConditionsTests(unittest.TestCase):
    def test_equal_weights_give_leftover_cents_to_earlier_symbols(self):
        self.assertEqual(equal_weights(3), [Decimal("33.34"), Decimal("33.33"), Decimal("33.33")])
        self.assertEqual(equal_weights(1), [Decimal("100.00")])
        self.assertEqual(sum(equal_weights(40)), Decimal(100))

    def test_auto_weights_are_equal_and_keep_the_minimum(self):
        result = resolve_conditions(
            payload(weights={"mode": "AUTO", "minimumWeightPercent": Decimal("10.5")}), TODAY)

        self.assertEqual(result["symbols"], ["NVDA", "SPY", "BRK-B"])
        self.assertEqual(result["period"], {"startDate": "2023-12-06", "endDate": "2026-12-06"})
        self.assertEqual(result["riskTarget"], "MAX_DRAWDOWN")
        self.assertEqual(result["weights"]["mode"], "AUTO")
        self.assertEqual(result["weights"]["minimumWeightPercent"], Decimal("10.5"))
        self.assertEqual(
            [item["weightPercent"] for item in result["weights"]["allocations"]],
            [Decimal("33.34"), Decimal("33.33"), Decimal("33.33")])

    def test_auto_minimum_defaults_to_zero_and_may_equal_the_equal_weight(self):
        result = resolve_conditions(payload(symbols=["NVDA", "SPY"], weights={"mode": "AUTO"}), TODAY)
        self.assertEqual(result["weights"]["minimumWeightPercent"], 0)

        result = resolve_conditions(payload(
            weights={"mode": "AUTO", "minimumWeightPercent": None, "allocations": None}), TODAY)
        self.assertEqual(result["weights"]["minimumWeightPercent"], 0)

        result = resolve_conditions(
            payload(symbols=["NVDA", "SPY"], weights={"mode": "AUTO", "minimumWeightPercent": 50}), TODAY)
        self.assertEqual(result["weights"]["minimumWeightPercent"], 50)

    def test_manual_weights_are_kept_exactly(self):
        weights = {"mode": "MANUAL", "allocations": [
            {"symbol": "NVDA", "weightPercent": Decimal("50.25")},
            {"symbol": "SPY", "weightPercent": 30},
            {"symbol": "BRK-B", "weightPercent": Decimal("19.75")},
        ]}
        result = resolve_conditions(payload(weights=weights), TODAY)

        self.assertEqual(result["weights"]["mode"], "MANUAL")
        self.assertNotIn("minimumWeightPercent", result["weights"])
        self.assertEqual(
            [(item["symbol"], item["weightPercent"]) for item in result["weights"]["allocations"]],
            [("NVDA", Decimal("50.25")), ("SPY", 30), ("BRK-B", Decimal("19.75"))])

    def test_single_symbol_manual_weight_must_be_100(self):
        one = {"mode": "MANUAL", "allocations": [{"symbol": "NVDA", "weightPercent": 100}]}
        result = resolve_conditions(payload(symbols=["NVDA"], weights=one), TODAY)
        self.assertEqual(result["weights"]["allocations"][0]["weightPercent"], 100)

        one["allocations"][0]["weightPercent"] = 99
        self.assertIn("weights.allocations", failures(payload(symbols=["NVDA"], weights=one)))

    def test_rejects_invalid_symbols(self):
        self.assertIn("symbols", failures(payload(symbols=[])))
        self.assertIn("symbols", failures(payload(symbols=None)))
        self.assertIn("symbols", failures(payload(symbols=["nvda"])))
        self.assertIn("symbols", failures(payload(symbols=["NVDA", "NVDA"])))
        self.assertIn("symbols", failures(payload(symbols=[f"S{n}" for n in range(41)])))

    def test_rejects_invalid_periods(self):
        def period(start, end):
            return payload(period={"startDate": start, "endDate": end})

        self.assertIn("period.endDate", failures(period("2026-01-02", "2026-01-01")))
        self.assertIn("period.endDate", failures(period("2026-01-01", "2026-01-01")))
        self.assertIn("period.endDate", failures(period("2026-01-01", "2026-12-07")))
        self.assertIn("period", failures(period("2026-10-01", "2026-12-06")))
        self.assertIn("period.startDate", failures(period("2026-02-30", "2026-12-06")))
        self.assertIn("period.endDate", failures(period("2026-01-01", "20261206")))
        self.assertIn("period", failures(payload(period=None)))
        resolve_conditions(period("2026-09-08", "2026-12-06"), TODAY)

    def test_rejects_invalid_risk_targets(self):
        self.assertIn("riskTarget", failures(payload(riskTarget="SHARPE")))
        self.assertIn("riskTarget", failures(payload(riskTarget=None)))

    def test_rejects_invalid_weights(self):
        def manual(*percents, symbols=("NVDA", "SPY")):
            return payload(symbols=list(symbols), weights={"mode": "MANUAL", "allocations": [
                {"symbol": symbol, "weightPercent": percent} for symbol, percent in zip(symbols, percents)
            ]})

        self.assertIn("weights.mode", failures(payload(weights={"mode": "OPTIMIZED"})))
        self.assertIn("weights.allocations", failures(manual(60, 30)))
        self.assertIn("weights.allocations", failures(manual(Decimal("60.01"), 40)))
        self.assertIn("weights.allocations[1].weightPercent", failures(manual(100, 0)))
        self.assertIn("weights.allocations[1].weightPercent", failures(manual(110, -10)))
        self.assertIn("weights.allocations[0].weightPercent", failures(manual(Decimal("50.005"), Decimal("49.995"))))
        self.assertIn("weights.allocations[0].weightPercent", failures(manual("50", 50)))
        self.assertIn("weights.allocations[0].weightPercent", failures(manual(True, 99)))
        self.assertIn("weights.allocations", failures(payload(
            symbols=["NVDA", "SPY"], weights={"mode": "MANUAL", "allocations": [
                {"symbol": "SPY", "weightPercent": 50}, {"symbol": "NVDA", "weightPercent": 50}]})))
        self.assertIn("weights.allocations", failures(payload(weights={"mode": "MANUAL"})))
        self.assertIn("weights.allocations", failures(payload(
            weights={"mode": "AUTO", "allocations": [{"symbol": "NVDA", "weightPercent": 100}]})))

    def test_rejects_invalid_auto_minimums(self):
        def auto(minimum, symbols=("NVDA", "SPY", "BRK-B")):
            return payload(symbols=list(symbols), weights={"mode": "AUTO", "minimumWeightPercent": minimum})

        self.assertIn("weights.minimumWeightPercent", failures(auto(Decimal("33.35"))))
        self.assertIn("weights.minimumWeightPercent", failures(auto(-1)))
        self.assertIn("weights.minimumWeightPercent", failures(auto(Decimal("1.001"))))
        self.assertIn("weights.minimumWeightPercent", failures(auto("10")))
        self.assertIn("weights.minimumWeightPercent", failures(payload(
            weights={"mode": "MANUAL", "minimumWeightPercent": 5, "allocations": []})))

    def test_rejects_numbers_beyond_the_decimal_precision_without_crashing(self):
        for huge in (Decimal("1E+30"), 10**30, Decimal("1E+999"), Decimal("-1E+30"), Decimal("1E-999")):
            with self.subTest(huge=huge):
                found = failures(payload(weights={"mode": "AUTO", "minimumWeightPercent": huge}))
                self.assertIn("weights.minimumWeightPercent", found)
                found = failures(payload(symbols=["NVDA"], weights={"mode": "MANUAL", "allocations": [
                    {"symbol": "NVDA", "weightPercent": huge}]}))
                self.assertIn("weights.allocations[0].weightPercent", found)

    def test_negative_zero_minimum_is_normalized(self):
        result = resolve_conditions(payload(weights={"mode": "AUTO", "minimumWeightPercent": Decimal("-0.0")}), TODAY)
        self.assertEqual(str(result["weights"]["minimumWeightPercent"]), "0")

    def test_reports_every_problem_at_once(self):
        found = failures(payload(
            symbols=[], period={"startDate": "bad", "endDate": "2026-12-06"}, riskTarget="X",
            weights={"mode": "AUTO"}))
        self.assertEqual(set(found), {"symbols", "period.startDate", "riskTarget"})

    def test_rejects_non_object_payload(self):
        self.assertEqual(set(failures([])), {"symbols", "period", "riskTarget", "weights.mode"})


class ConditionsServerTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), AnalysisDemoHandler)
        cls.thread = Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.url = f"http://127.0.0.1:{cls.server.server_address[1]}"

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join()

    def post(self, body, path="/portfolio-conditions"):
        data = body if isinstance(body, bytes) else json.dumps(body).encode("utf-8")
        request = Request(self.url + path, data=data, headers={"Content-Type": "application/json"})
        try:
            with urlopen(request, timeout=5) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            with error:
                return error.code, json.load(error) if error.headers.get("Content-Type") == "application/json" else None

    def test_confirms_valid_conditions(self):
        status, body = self.post(payload(
            period={"startDate": "2024-01-01", "endDate": "2025-01-01"},
            weights={"mode": "AUTO", "minimumWeightPercent": 5.5}))

        self.assertEqual(status, 200)
        self.assertEqual(body["weights"]["minimumWeightPercent"], 5.5)
        self.assertEqual(
            [item["weightPercent"] for item in body["weights"]["allocations"]], [33.34, 33.33, 33.33])

    def test_reports_invalid_conditions_as_unprocessable(self):
        status, body = self.post(payload(riskTarget="SHARPE"))

        self.assertEqual(status, 422)
        self.assertEqual(body["errors"][0]["field"], "riskTarget")

    def test_rejects_malformed_bodies_and_other_paths(self):
        self.assertEqual(self.post(b"{not json")[0], 400)
        self.assertEqual(self.post(b"")[0], 400)
        self.assertEqual(self.post(b"x" * (64 * 1024 + 1))[0], 400)
        self.assertEqual(self.post({}, path="/elsewhere")[0], 404)

    def test_rejects_deeply_nested_json_and_bodies_without_a_length(self):
        status, body = self.post(b"[" * 30000)
        self.assertEqual(status, 400)
        self.assertEqual(body["errors"][0]["field"], "body")

        with socket.create_connection(self.server.server_address, timeout=5) as connection:
            connection.sendall(
                b"POST /portfolio-conditions HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n"
                b"2\r\n{}\r\n0\r\n\r\n"
            )
            self.assertTrue(connection.recv(4096).startswith(b"HTTP/1.0 400"))

    def test_huge_numbers_get_field_errors_over_http(self):
        status, body = self.post(payload(weights={"mode": "AUTO", "minimumWeightPercent": 1e30}))
        self.assertEqual((status, body["errors"][0]["field"]), (422, "weights.minimumWeightPercent"))
        raw = json.dumps(payload(weights={"mode": "AUTO", "minimumWeightPercent": 0})).replace(
            '"minimumWeightPercent": 0', '"minimumWeightPercent": 1e999').encode("utf-8")
        status, body = self.post(raw)
        self.assertEqual((status, body["errors"][0]["field"]), (422, "weights.minimumWeightPercent"))

    def test_example_endpoint_still_responds(self):
        with urlopen(self.url + "/analysis-demo", timeout=5) as response:
            body = json.load(response)
        self.assertEqual(body, {"cumulativeReturn": 0.1, "maximumDrawdown": 0.25})


if __name__ == "__main__":
    unittest.main()
