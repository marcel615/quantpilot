from datetime import date, timedelta
from decimal import Decimal
from http.server import ThreadingHTTPServer
import json
from math import sqrt
from threading import Thread
from unittest import TestCase, main
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import resolve_conditions
from market_data import alpaca
from market_data.alpaca import DataError
from portfolio_risk.metrics import Holding, analyze, crash_boundary, daily_returns, pearson
from portfolio_risk.service import (
    DataSourceUnavailable,
    InsufficientData,
    analyze_portfolio,
    provider_getter,
)

DATES = [f"2025-03-{day:02d}" for day in range(3, 9)]
# Alternating +10% / -10% days, and the mirror image.
UP_DOWN = [Decimal(value) for value in ("100", "110", "99", "108.9", "98.01", "107.811")]
DOWN_UP = [Decimal(value) for value in ("100", "90", "99", "89.1", "98.01", "88.209")]
ANNUALIZE = sqrt(252)


def holdings(first_weight, second_weight):
    return [
        Holding("UPD", Decimal(first_weight), "Technology", UP_DOWN),
        Holding("DNU", Decimal(second_weight), "", DOWN_UP),
    ]


class MetricsTests(TestCase):
    def test_offsetting_holdings_produce_a_flat_portfolio(self):
        result = analyze(holdings("50.00", "50.00"), DATES)

        portfolio = result["portfolio"]
        self.assertEqual(portfolio["cumulativeReturn"], 0.0)
        self.assertEqual(portfolio["dailyVolatility"], 0.0)
        self.assertEqual(portfolio["maxDrawdown"], {"value": 0.0, "peakDate": None, "troughDate": None})
        self.assertEqual(result["crashDays"]["count"], 0)
        self.assertIsNone(result["crashDays"]["averageReturn"])
        self.assertEqual(result["coDecline"], {"days": 0, "ratio": 0.0})
        correlation = result["correlation"]
        self.assertEqual(correlation["symbols"], ["UPD", "DNU"])
        self.assertAlmostEqual(correlation["matrix"][0][1] or 0, -1.0)
        self.assertAlmostEqual(correlation["matrix"][1][0] or 0, -1.0)
        self.assertAlmostEqual(correlation["averagePairwise"] or 0, -1.0)

    def test_weighted_portfolio_metrics_match_hand_calculation(self):
        # 0.6 * (+-10%) + 0.4 * (-+10%) gives +2%, -2%, +2%, -2%, +2%.
        result = analyze(holdings("60.00", "40.00"), DATES)

        portfolio = result["portfolio"]
        self.assertAlmostEqual(portfolio["cumulativeReturn"], 1.02**3 * 0.98**2 - 1)
        daily = sqrt(0.00192 / 4)
        self.assertAlmostEqual(portfolio["dailyVolatility"], daily)
        self.assertAlmostEqual(portfolio["annualizedVolatility"], daily * ANNUALIZE)
        drawdown = portfolio["maxDrawdown"]
        self.assertAlmostEqual(drawdown["value"], 1 - 1.02 * 0.98 * 1.02 * 0.98 / 1.02)
        self.assertEqual((drawdown["peakDate"], drawdown["troughDate"]), (DATES[1], DATES[4]))

    def test_crash_days_include_every_return_tied_at_the_boundary(self):
        result = analyze(holdings("60.00", "40.00"), DATES)

        crash = result["crashDays"]
        self.assertAlmostEqual(crash["boundary"], -0.02)
        self.assertEqual(crash["count"], 2)
        self.assertAlmostEqual(crash["averageReturn"] or 0, -0.02)
        self.assertAlmostEqual(crash["worstReturn"] or 0, -0.02)
        self.assertEqual(crash["worstDate"], DATES[2])
        up_down, down_up = result["holdings"]
        self.assertAlmostEqual(up_down["crashDayAverageReturn"] or 0, -0.1)
        self.assertEqual(up_down["crashDayDeclineRatio"], 1.0)
        self.assertAlmostEqual(down_up["crashDayAverageReturn"] or 0, 0.1)
        self.assertEqual(down_up["crashDayDeclineRatio"], 0.0)

    def test_holding_metrics_match_hand_calculation(self):
        up_down = analyze(holdings("60.00", "40.00"), DATES)["holdings"][0]

        self.assertEqual(up_down["weightPercent"], Decimal("60.00"))
        self.assertAlmostEqual(up_down["cumulativeReturn"], 0.07811)
        self.assertAlmostEqual(up_down["annualizedVolatility"], sqrt(0.012) * ANNUALIZE)
        self.assertAlmostEqual(up_down["maxDrawdown"], 0.109)
        self.assertEqual(up_down["sector"], "Technology")

    def test_crash_boundary_is_the_ceiling_tenth_smallest_return(self):
        def ordered(count):
            return [Decimal(index) for index in range(count, 0, -1)]

        self.assertEqual(crash_boundary(ordered(10)), 1)
        self.assertEqual(crash_boundary(ordered(11)), 2)
        self.assertEqual(crash_boundary(ordered(20)), 2)
        self.assertEqual(crash_boundary(ordered(25)), 3)

    def test_no_crash_day_when_every_return_is_positive(self):
        rising = [Decimal(value) for value in ("100", "101", "102.01", "103.0301")]
        result = analyze([Holding("UP", Decimal(100), "Tech", rising)], DATES[:4])

        self.assertGreater(result["crashDays"]["boundary"], 0)
        self.assertEqual(result["crashDays"]["count"], 0)
        self.assertIsNone(result["crashDays"]["worstDate"])
        self.assertIsNone(result["holdings"][0]["crashDayAverageReturn"])

    def test_single_holding_has_no_co_decline_or_pair_correlation(self):
        result = analyze([Holding("UPD", Decimal(100), "Technology", UP_DOWN)], DATES)

        self.assertIsNone(result["coDecline"])
        self.assertEqual(result["correlation"]["matrix"], [[1.0]])
        self.assertIsNone(result["correlation"]["averagePairwise"])
        self.assertEqual(result["crashDays"]["count"], 2)

    def test_returns_equal_in_float_precision_have_no_correlation(self):
        steady = [Decimal(100) * Decimal("1.01") ** day for day in range(61)]
        noisy = daily_returns(steady)
        varied = [Decimal("0.01"), Decimal("-0.02")] * 30

        self.assertGreater(len(set(noisy)), 1)  # rounding noise: distinct decimals ...
        self.assertEqual(len({float(item) for item in noisy}), 1)  # ... but one float
        self.assertIsNone(pearson(noisy, varied))

    def test_flat_prices_have_no_correlation(self):
        flat = [Decimal(100)] * 6
        result = analyze(
            [Holding("UPD", Decimal(50), "Technology", UP_DOWN), Holding("FLAT", Decimal(50), "", flat)],
            DATES,
        )

        self.assertEqual(result["correlation"]["matrix"], [[1.0, None], [None, None]])
        self.assertIsNone(result["correlation"]["averagePairwise"])
        self.assertEqual(result["holdings"][1]["annualizedVolatility"], 0.0)

    def test_every_holding_falling_together_is_counted(self):
        falling = [Decimal(value) for value in ("100", "99", "98", "99", "98", "97")]
        mixed = [Decimal(value) for value in ("100", "99", "99.5", "98", "98.5", "97.5")]
        result = analyze(
            [Holding("A", Decimal(50), "", falling), Holding("B", Decimal(50), "", mixed)], DATES
        )

        # Both fall on the first and fifth returns; on the third only B falls and on the second only A.
        self.assertEqual(result["coDecline"], {"days": 2, "ratio": 0.4})

    def test_sector_concentration_groups_weights_and_names_the_unclassified(self):
        flat = [Decimal(100)] * 6
        result = analyze(
            [
                Holding("A", Decimal("50.00"), "Technology", UP_DOWN),
                Holding("B", Decimal("30.00"), "", DOWN_UP),
                Holding("C", Decimal("20.00"), "Technology", flat),
            ],
            DATES,
        )

        concentration = result["sectorConcentration"]
        self.assertEqual(
            concentration["sectors"],
            [
                {"sector": "Technology", "weightPercent": Decimal("70.00")},
                {"sector": "미분류", "weightPercent": Decimal("30.00")},
            ],
        )
        self.assertEqual(concentration["largestSector"]["sector"], "Technology")
        self.assertAlmostEqual(concentration["herfindahlIndex"], 0.7**2 + 0.3**2)


def weekdays(start, count):
    days, day = [], start
    while len(days) < count:
        if day.weekday() < 5:
            days.append(day)
        day += timedelta(days=1)
    return days


SESSIONS = weekdays(date(2025, 3, 3), 25)
FIRST, LAST = SESSIONS[0], SESSIONS[-1]
CONDITIONS = {
    "symbols": ["GROW", "FLAT"],
    "period": {"startDate": "2025-01-01", "endDate": "2025-04-30"},
    "riskTarget": "MAX_DRAWDOWN",
    "weights": {"mode": "MANUAL", "allocations": [
        {"symbol": "GROW", "weightPercent": 50}, {"symbol": "FLAT", "weightPercent": 50}]},
}


class FakeAlpaca:
    """Serves one split-adjusted close per session: GROW gains 1% a day, FLAT never moves."""

    def __init__(self, sessions=SESSIONS, skipped=()):
        self.sessions = sessions
        self.skipped = set(skipped)
        self.calls = []

    def __call__(self, url, params):
        self.calls.append((url, dict(params)))
        if url == alpaca.CALENDAR_URL:
            start, end = (date.fromisoformat(str(params[key])) for key in ("start", "end"))
            return json.dumps([
                {"date": day.isoformat(), "open": "09:30", "close": "16:00"}
                for day in self.sessions if start <= day <= end
            ])
        assert url == alpaca.BARS_URL and params["adjustment"] == "split" and params["feed"] == "iex"
        start, end = (params[key][:10] for key in ("start", "end"))
        bars = {}
        for symbol in params["symbols"].split(","):
            bars[symbol] = [
                self.bar(symbol, index, day) for index, day in enumerate(self.sessions)
                if start <= day.isoformat() <= end and (symbol, day) not in self.skipped
            ]
        return json.dumps({"bars": bars, "next_page_token": None})

    @staticmethod
    def bar(symbol, index, day):
        close = round(100 * 1.01**index, 6) if symbol == "GROW" else 50
        return {"t": f"{day.isoformat()}T12:00:00Z", "o": close, "h": close, "l": close, "c": close, "v": 1000}


class ServiceTests(TestCase):
    def confirmed(self):
        return resolve_conditions(CONDITIONS, date(2026, 12, 7))

    def test_analyzes_closed_sessions_from_provider_prices(self):
        provider = FakeAlpaca()

        result = analyze_portfolio(
            self.confirmed(), {"GROW": "Technology"}, provider, today=LAST + timedelta(days=1)
        )

        self.assertEqual(
            result["dataPeriod"],
            {"startDate": FIRST.isoformat(), "endDate": LAST.isoformat(), "tradingDays": 25, "returnDays": 24},
        )
        self.assertAlmostEqual(result["portfolio"]["cumulativeReturn"], 1.005**24 - 1)
        self.assertAlmostEqual(result["portfolio"]["annualizedVolatility"], 0.0, places=6)
        self.assertEqual(result["crashDays"]["count"], 0)
        self.assertEqual(result["coDecline"], {"days": 0, "ratio": 0.0})
        matrix = result["correlation"]["matrix"]
        self.assertAlmostEqual(matrix[0][0], 1.0)
        self.assertEqual(matrix[0][1:] + matrix[1], [None, None, None])
        sectors = result["sectorConcentration"]
        self.assertEqual([item["sector"] for item in sectors["sectors"]], ["Technology", "미분류"])
        self.assertAlmostEqual(sectors["herfindahlIndex"], 0.5)
        self.assertEqual(result["conditions"]["symbols"], ["GROW", "FLAT"])

    def test_only_prices_are_requested_for_split_adjusted_closes(self):
        provider = FakeAlpaca()
        analyze_portfolio(self.confirmed(), {}, provider, today=LAST + timedelta(days=1))

        bar_calls = [params for url, params in provider.calls if url == alpaca.BARS_URL]
        self.assertTrue(bar_calls)
        self.assertEqual({params["adjustment"] for params in bar_calls}, {"split"})

    def test_the_session_in_progress_today_is_never_requested(self):
        provider = FakeAlpaca()
        today = SESSIONS[-3]

        result = analyze_portfolio(self.confirmed(), {}, provider, today=today)

        self.assertEqual(result["dataPeriod"]["endDate"], SESSIONS[-4].isoformat())
        requested_ends = [str(params["end"])[:10] for _, params in provider.calls if "end" in params]
        self.assertTrue(requested_ends)
        self.assertTrue(all(end < today.isoformat() for end in requested_ends))

    def test_missing_prices_are_reported_per_symbol_without_filling(self):
        provider = FakeAlpaca(skipped=[("FLAT", SESSIONS[4]), ("FLAT", SESSIONS[9])])

        with self.assertRaises(InsufficientData) as raised:
            analyze_portfolio(self.confirmed(), {}, provider, today=LAST + timedelta(days=1))

        (error,) = raised.exception.errors
        self.assertEqual(error.field, "symbols[1]")
        self.assertIn("FLAT", error.message)
        self.assertIn(SESSIONS[4].isoformat(), error.message)
        self.assertIn("2개", error.message)

    def test_too_few_completed_sessions_is_a_period_shortage(self):
        provider = FakeAlpaca(sessions=SESSIONS[:10])

        with self.assertRaises(InsufficientData) as raised:
            analyze_portfolio(self.confirmed(), {}, provider, today=LAST + timedelta(days=1))
        self.assertEqual(raised.exception.errors[0].field, "period")

    def test_a_period_ending_today_has_no_completed_session(self):
        conditions = resolve_conditions(
            {**CONDITIONS, "period": {"startDate": "2025-01-01", "endDate": "2025-04-30"}},
            date(2025, 4, 30),
        )
        with self.assertRaises(InsufficientData):
            analyze_portfolio(conditions, {}, FakeAlpaca(), today=date(2025, 1, 1))

    def test_provider_failures_are_not_data_shortages(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        with self.assertRaises(DataSourceUnavailable):
            analyze_portfolio(self.confirmed(), {}, failing, today=LAST + timedelta(days=1))

    def test_invalid_provider_data_fails_the_whole_analysis(self):
        provider = FakeAlpaca()
        original = provider.bar
        provider.bar = lambda symbol, index, day: {**original(symbol, index, day), "c": 0}

        with self.assertRaises(DataSourceUnavailable):
            analyze_portfolio(self.confirmed(), {}, provider, today=LAST + timedelta(days=1))

    def test_missing_credentials_make_the_provider_unavailable(self):
        with patch("portfolio_risk.service.Alpaca.from_local_settings", side_effect=DataError("no keys")):
            with self.assertRaises(DataSourceUnavailable):
                provider_getter()


class RiskServerTests(TestCase):
    @classmethod
    def setUpClass(cls):
        class Handler(AnalysisDemoHandler):
            provider = FakeAlpaca()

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
            self.url + "/portfolio-risk", data=json.dumps(body).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        try:
            with urlopen(request, timeout=5) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            with error:
                return error.code, json.load(error)

    def test_returns_confirmed_conditions_with_the_metrics(self):
        status, body = self.post({**CONDITIONS, "sectors": {"GROW": "Technology", "FLAT": "Utilities"}})

        self.assertEqual(status, 200)
        self.assertEqual(body["conditions"]["weights"]["allocations"][0], {"symbol": "GROW", "weightPercent": 50})
        self.assertAlmostEqual(body["portfolio"]["cumulativeReturn"], 1.005**24 - 1)
        self.assertEqual([item["sector"] for item in body["sectorConcentration"]["sectors"]], ["Technology", "Utilities"])
        self.assertIsNone(body["correlation"]["averagePairwise"])

    def test_invalid_conditions_and_sectors_are_unprocessable(self):
        status, body = self.post({**CONDITIONS, "riskTarget": "SHARPE"})
        self.assertEqual((status, body["errors"][0]["field"]), (422, "riskTarget"))

        status, body = self.post({**CONDITIONS, "sectors": {"GROW": 3}})
        self.assertEqual((status, body["errors"][0]["field"]), (422, "sectors"))

    def test_missing_prices_are_a_conflict_listing_the_symbols(self):
        self.handler.provider = FakeAlpaca(skipped=[("GROW", SESSIONS[2])])
        self.addCleanup(setattr, self.handler, "provider", FakeAlpaca())

        status, body = self.post(CONDITIONS)

        self.assertEqual(status, 409)
        self.assertEqual(body["errors"][0]["field"], "symbols[0]")

    def test_provider_outage_is_service_unavailable(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        self.handler.provider = staticmethod(failing)
        self.addCleanup(setattr, self.handler, "provider", FakeAlpaca())

        status, body = self.post(CONDITIONS)

        self.assertEqual((status, body["errors"][0]["field"]), (503, "body"))


if __name__ == "__main__":
    main()
