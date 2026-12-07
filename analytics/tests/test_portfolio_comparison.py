from datetime import date, timedelta
from decimal import Decimal
from http.server import ThreadingHTTPServer
import json
from math import sqrt
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread
from unittest import TestCase, main
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import InvalidConditions, resolve_conditions
from market_data.alpaca import DataError
from portfolio_comparison.__main__ import main as run_cli
from portfolio_comparison.scenarios import parse_scenarios
from portfolio_comparison.service import compare_portfolios
from portfolio_risk.service import DataSourceUnavailable, InsufficientData
from test_portfolio_risk import CONDITIONS, FIRST, LAST, SESSIONS, FakeAlpaca

TODAY = LAST + timedelta(days=1)
ANNUALIZE = sqrt(252)


class MovingAlpaca(FakeAlpaca):
    """GROW gains 1% a day, FLAT never moves, SWING alternates +5% and -5%, others stay at 80."""

    @staticmethod
    def bar(symbol, index, day):
        close = {
            "GROW": 100 * 1.01**index,
            "FLAT": 50,
            "SWING": 100 * (1.05 * 0.95) ** (index // 2) * (1.05 if index % 2 else 1),
        }.get(symbol, 80)
        close = round(close, 8)
        return {
            "t": f"{day.isoformat()}T12:00:00Z",
            "o": close,
            "h": close,
            "l": close,
            "c": close,
            "v": 1000,
        }


def base():
    return resolve_conditions(CONDITIONS, date(2026, 12, 7))


def allocations(**weights):
    return [
        {"symbol": symbol, "weightPercent": weight}
        for symbol, weight in weights.items()
    ]


def cash(name="현금 20%", percent=20):
    return {"name": name, "type": "CASH", "cashPercent": percent}


def candidate(name="SWING 20%", **weights):
    return {
        "name": name,
        "type": "CANDIDATE",
        "candidates": allocations(**(weights or {"SWING": 20})),
    }


def compare(scenarios, provider=None):
    confirmed = base()
    return compare_portfolios(
        confirmed,
        parse_scenarios(scenarios, confirmed),
        provider or MovingAlpaca(),
        TODAY,
    )


class ComparisonTests(TestCase):
    def test_the_base_portfolio_is_the_confirmed_conditions(self):
        result = compare([cash()])

        self.assertEqual(
            result["dataPeriod"],
            {
                "startDate": FIRST.isoformat(),
                "endDate": LAST.isoformat(),
                "tradingDays": 25,
                "returnDays": 24,
            },
        )
        self.assertEqual(result["conditions"]["symbols"], ["GROW", "FLAT"])
        self.assertEqual(
            result["base"]["positions"],
            [
                {"symbol": "GROW", "kind": "ASSET", "weightPercent": Decimal("50")},
                {"symbol": "FLAT", "kind": "ASSET", "weightPercent": Decimal("50")},
            ],
        )
        metrics = result["base"]["metrics"]
        self.assertAlmostEqual(metrics["cumulativeReturn"], 1.005**24 - 1)
        self.assertAlmostEqual(metrics["annualizedVolatility"], 0.0, places=6)
        self.assertAlmostEqual(metrics["maxDrawdown"]["value"], 0.0)

    def test_virtual_cash_scales_the_base_down_and_earns_nothing(self):
        (scenario,) = compare([cash()])["scenarios"]

        self.assertEqual(
            scenario["positions"],
            [
                {"symbol": "GROW", "kind": "ASSET", "weightPercent": Decimal("40")},
                {"symbol": "FLAT", "kind": "ASSET", "weightPercent": Decimal("40")},
                {"symbol": None, "kind": "CASH", "weightPercent": Decimal("20")},
            ],
        )
        self.assertAlmostEqual(scenario["metrics"]["cumulativeReturn"], 1.004**24 - 1)
        self.assertAlmostEqual(
            scenario["versusBase"]["cumulativeReturnPoints"],
            (1.004**24 - 1.005**24) * 100,
        )
        self.assertIsNone(scenario["matchedCash"])
        self.assertIsNone(scenario["versusMatchedCash"])

    def test_candidate_inclusion_matches_hand_calculation(self):
        (scenario,) = compare([candidate()])["scenarios"]

        # 0.4 * 1% from GROW plus 0.2 * (+5% | -5%) from SWING: +1.4% and -0.6% alternate.
        self.assertEqual(
            [(item["symbol"], item["weightPercent"]) for item in scenario["positions"]],
            [
                ("GROW", Decimal("40")),
                ("FLAT", Decimal("40")),
                ("SWING", Decimal("20")),
            ],
        )
        metrics = scenario["metrics"]
        self.assertAlmostEqual(
            metrics["cumulativeReturn"], (1.014 * 0.994) ** 12 - 1, places=6
        )
        self.assertAlmostEqual(
            metrics["annualizedVolatility"],
            sqrt(24 * 0.01**2 / 23) * ANNUALIZE,
            places=6,
        )
        drawdown = metrics["maxDrawdown"]
        self.assertAlmostEqual(drawdown["value"], 0.006, places=6)
        # Every down day falls exactly 0.6% from the day before, so the trough follows its peak.
        sessions = [day.isoformat() for day in SESSIONS]
        self.assertEqual(
            sessions.index(drawdown["troughDate"]),
            sessions.index(drawdown["peakDate"]) + 1,
        )

    def test_candidate_effect_is_split_between_less_risk_and_the_new_asset(self):
        (scenario,) = compare([candidate()])["scenarios"]

        matched = scenario["matchedCash"]
        self.assertEqual(matched["cashPercent"], Decimal("20"))
        self.assertEqual(
            matched["positions"][-1],
            {"symbol": None, "kind": "CASH", "weightPercent": Decimal("20")},
        )
        self.assertAlmostEqual(matched["metrics"]["cumulativeReturn"], 1.004**24 - 1)
        for key in (
            "cumulativeReturnPoints",
            "annualizedVolatilityPoints",
            "maxDrawdownPoints",
        ):
            with self.subTest(key=key):
                self.assertAlmostEqual(
                    scenario["versusBase"][key],
                    matched["versusBase"][key] + scenario["versusMatchedCash"][key],
                )
        self.assertGreater(
            scenario["versusMatchedCash"]["annualizedVolatilityPoints"], 0
        )
        self.assertAlmostEqual(
            scenario["versusMatchedCash"]["maxDrawdownPoints"], 0.6, places=4
        )

    def test_weight_adjustment_keeps_the_symbols_with_new_weights(self):
        (scenario,) = compare(
            [
                {
                    "name": "성장 비중 확대",
                    "type": "WEIGHT_ADJUSTMENT",
                    "allocations": allocations(GROW=80, FLAT=20),
                }
            ]
        )["scenarios"]

        self.assertAlmostEqual(scenario["metrics"]["cumulativeReturn"], 1.008**24 - 1)
        self.assertAlmostEqual(
            scenario["versusBase"]["cumulativeReturnPoints"],
            (1.008**24 - 1.005**24) * 100,
        )

    def test_a_custom_portfolio_may_use_symbols_outside_the_base(self):
        (scenario,) = compare(
            [
                {
                    "name": "SWING 단독",
                    "type": "CUSTOM",
                    "allocations": allocations(SWING=100),
                }
            ]
        )["scenarios"]

        self.assertAlmostEqual(
            scenario["metrics"]["cumulativeReturn"], (1.05 * 0.95) ** 12 - 1, places=6
        )
        # SWING peaks after the first +5% day and ends 0.9975 ** 12 of its start.
        self.assertAlmostEqual(
            scenario["metrics"]["maxDrawdown"]["value"], 1 - 0.9975**12 / 1.05, places=6
        )

    def test_every_portfolio_is_priced_on_one_shared_set_of_sessions(self):
        provider = MovingAlpaca()
        result = compare(
            [
                cash(),
                candidate(),
                {
                    "name": "사용자",
                    "type": "CUSTOM",
                    "allocations": allocations(SWING=60, OTHR=40),
                },
            ],
            provider,
        )

        bar_calls = [params for url, params in provider.calls if "symbols" in params]
        self.assertTrue(bar_calls)
        for params in bar_calls:
            self.assertEqual(
                set(params["symbols"].split(",")), {"GROW", "FLAT", "SWING", "OTHR"}
            )
        self.assertEqual(result["dataPeriod"]["tradingDays"], 25)

    def test_a_candidate_missing_a_session_is_a_shortage_not_a_shorter_period(self):
        provider = MovingAlpaca(skipped=[("SWING", SESSIONS[7])])

        with self.assertRaises(InsufficientData) as raised:
            compare([cash(), candidate()], provider)

        (error,) = raised.exception.errors
        self.assertEqual(error.field, "scenarios[1].candidates[0].symbol")
        self.assertIn("SWING", error.message)
        self.assertIn(SESSIONS[7].isoformat(), error.message)

    def test_a_missing_base_price_is_reported_on_the_base_symbol(self):
        provider = MovingAlpaca(skipped=[("GROW", SESSIONS[3])])

        with self.assertRaises(InsufficientData) as raised:
            compare([cash()], provider)
        self.assertEqual(raised.exception.errors[0].field, "symbols[0]")

    def test_provider_failures_are_not_data_shortages(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        with self.assertRaises(DataSourceUnavailable):
            compare([cash()], failing)


class ScenarioValidationTests(TestCase):
    def errors(self, scenarios):
        with self.assertRaises(InvalidConditions) as raised:
            parse_scenarios(scenarios, base())
        return {(item.field) for item in raised.exception.errors}

    def test_between_one_and_five_scenarios_are_required(self):
        self.assertEqual(self.errors([]), {"scenarios"})
        self.assertEqual(self.errors(None), {"scenarios"})
        self.assertEqual(
            self.errors([cash(f"현금 {index}", index + 1) for index in range(6)]),
            {"scenarios"},
        )

    def test_names_are_required_short_and_unique(self):
        self.assertEqual(self.errors([cash(" ")]), {"scenarios[0].name"})
        self.assertEqual(self.errors([cash("가" * 41)]), {"scenarios[0].name"})
        self.assertEqual(
            self.errors([cash("같은 이름"), cash("같은 이름", 30)]),
            {"scenarios[1].name"},
        )

    def test_the_type_is_one_of_the_four_kinds(self):
        self.assertEqual(
            self.errors([{"name": "x", "type": "SHORT"}]), {"scenarios[0].type"}
        )
        self.assertEqual(self.errors(["x"]), {"scenarios[0]"})

    def test_cash_is_a_share_above_zero_and_below_one_hundred(self):
        for value in (0, 100, 120, -1, "20", True, Decimal("20.123")):
            with self.subTest(value=value):
                self.assertEqual(
                    self.errors([cash(percent=value)]), {"scenarios[0].cashPercent"}
                )

    def test_a_scenario_rejects_fields_of_another_type(self):
        scenario = {**cash(), "allocations": allocations(GROW=100)}
        self.assertEqual(self.errors([scenario]), {"scenarios[0].allocations"})

    def test_weight_adjustment_needs_the_base_symbols_in_order_summing_to_one_hundred(
        self,
    ):
        def adjustment(**weights):
            return [
                {
                    "name": "조정",
                    "type": "WEIGHT_ADJUSTMENT",
                    "allocations": allocations(**weights),
                }
            ]

        self.assertEqual(
            self.errors(adjustment(GROW=60, FLAT=30)), {"scenarios[0].allocations"}
        )
        self.assertEqual(
            self.errors(adjustment(FLAT=50, GROW=50)), {"scenarios[0].allocations"}
        )
        self.assertEqual(
            self.errors(adjustment(GROW=100)), {"scenarios[0].allocations"}
        )
        self.assertEqual(
            self.errors(adjustment(GROW=100, FLAT=0)),
            {"scenarios[0].allocations[1].weightPercent"},
        )

    def test_candidates_must_be_new_distinct_and_leave_room_for_the_base(self):
        self.assertEqual(
            self.errors([candidate(GROW=10)]), {"scenarios[0].candidates[0].symbol"}
        )
        self.assertEqual(
            self.errors([candidate(SWING=100)]), {"scenarios[0].candidates"}
        )
        self.assertEqual(
            self.errors([candidate(SWING=60, OTHR=40)]), {"scenarios[0].candidates"}
        )
        duplicated = {
            "name": "중복",
            "type": "CANDIDATE",
            "candidates": allocations(SWING=10) * 2,
        }
        self.assertEqual(
            self.errors([duplicated]), {"scenarios[0].candidates[1].symbol"}
        )
        malformed = {
            "name": "형식",
            "type": "CANDIDATE",
            "candidates": allocations(**{"sw ing": 10}),
        }
        self.assertEqual(
            self.errors([malformed]), {"scenarios[0].candidates[0].symbol"}
        )
        six = {
            "name": "여섯",
            "type": "CANDIDATE",
            "candidates": allocations(**{f"C{n}": 1 for n in range(6)}),
        }
        self.assertEqual(self.errors([six]), {"scenarios[0].candidates"})

    def test_custom_portfolios_sum_to_one_hundred(self):
        custom = {
            "name": "사용자",
            "type": "CUSTOM",
            "allocations": allocations(SWING=60, OTHR=30),
        }
        self.assertEqual(self.errors([custom]), {"scenarios[0].allocations"})

    def test_all_problems_are_reported_together(self):
        self.assertEqual(
            self.errors(
                [cash(percent=0), candidate(GROW=10), {"name": "", "type": "CASH"}]
            ),
            {
                "scenarios[0].cashPercent",
                "scenarios[1].candidates[0].symbol",
                "scenarios[2].name",
                "scenarios[2].cashPercent",
            },
        )

    def test_the_symbols_of_all_portfolios_are_capped(self):
        many = [f"S{index:02d}" for index in range(49)]
        custom = {
            "name": "많음",
            "type": "CUSTOM",
            "allocations": [
                {
                    "symbol": symbol,
                    "weightPercent": Decimal("2.04") if index < 48 else Decimal("2.08"),
                }
                for index, symbol in enumerate(many)
            ],
        }
        self.assertEqual(
            sum(item["weightPercent"] for item in custom["allocations"]),
            Decimal("100.00"),
        )
        self.assertEqual(self.errors([custom]), {"scenarios"})


class ComparisonServerTests(TestCase):
    @classmethod
    def setUpClass(cls):
        class Handler(AnalysisDemoHandler):
            provider = MovingAlpaca()

            def price_reader(self):
                return self.provider

        cls.handler = Handler
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        cls.thread = Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()
        cls.url = f"http://127.0.0.1:{cls.server.server_address[1]}"

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join()

    def post(self, body):
        request = Request(
            self.url + "/portfolio-comparison",
            data=json.dumps(body).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        try:
            with urlopen(request, timeout=5) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            with error:
                return error.code, json.load(error)

    def test_returns_the_base_and_every_scenario(self):
        status, body = self.post({**CONDITIONS, "scenarios": [cash(), candidate()]})

        self.assertEqual(status, 200)
        self.assertEqual(
            body["base"]["positions"][0],
            {"symbol": "GROW", "kind": "ASSET", "weightPercent": 50},
        )
        self.assertEqual(
            [item["name"] for item in body["scenarios"]], ["현금 20%", "SWING 20%"]
        )
        self.assertIsNone(body["scenarios"][0]["matchedCash"])
        self.assertEqual(body["scenarios"][1]["matchedCash"]["cashPercent"], 20)

    def test_condition_and_scenario_errors_are_unprocessable(self):
        status, body = self.post(
            {**CONDITIONS, "riskTarget": "SHARPE", "scenarios": [cash()]}
        )
        self.assertEqual((status, body["errors"][0]["field"]), (422, "riskTarget"))

        status, body = self.post({**CONDITIONS, "scenarios": [cash(percent=0)]})
        self.assertEqual(
            (status, body["errors"][0]["field"]), (422, "scenarios[0].cashPercent")
        )

        status, body = self.post(CONDITIONS)
        self.assertEqual((status, body["errors"][0]["field"]), (422, "scenarios"))

    def test_missing_prices_are_a_conflict_naming_the_field(self):
        self.handler.provider = MovingAlpaca(skipped=[("SWING", SESSIONS[2])])
        self.addCleanup(setattr, self.handler, "provider", MovingAlpaca())

        status, body = self.post({**CONDITIONS, "scenarios": [candidate()]})

        self.assertEqual(status, 409)
        self.assertEqual(
            body["errors"][0]["field"], "scenarios[0].candidates[0].symbol"
        )

    def test_provider_outage_is_service_unavailable(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        self.handler.provider = staticmethod(failing)
        self.addCleanup(setattr, self.handler, "provider", MovingAlpaca())

        status, body = self.post({**CONDITIONS, "scenarios": [cash()]})

        self.assertEqual((status, body["errors"][0]["field"]), (503, "body"))


class ComparisonCliTests(TestCase):
    def run_cli(self, request):
        with TemporaryDirectory() as directory:
            path = Path(directory) / "request.json"
            path.write_text(json.dumps(request), encoding="utf-8")
            with (
                patch(
                    "portfolio_comparison.__main__.Alpaca.from_local_settings"
                ) as settings,
                patch(
                    "portfolio_comparison.__main__.new_york_today", return_value=TODAY
                ),
                patch("builtins.print") as printed,
            ):
                settings.return_value.get = MovingAlpaca()
                code = run_cli(["--request", str(path)])
            return code, printed

    def test_prints_the_comparison_as_json(self):
        code, printed = self.run_cli({**CONDITIONS, "scenarios": [cash()]})

        self.assertEqual(code, 0)
        body = json.loads(printed.call_args.args[0])
        self.assertAlmostEqual(
            body["scenarios"][0]["metrics"]["cumulativeReturn"], 1.004**24 - 1
        )

    def test_invalid_scenarios_exit_with_two(self):
        code, _ = self.run_cli({**CONDITIONS, "scenarios": [cash(percent=0)]})

        self.assertEqual(code, 2)


if __name__ == "__main__":
    main()
