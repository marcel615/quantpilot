from datetime import date
from decimal import Decimal
from http.server import ThreadingHTTPServer
import json
from threading import Thread
from unittest import TestCase, main
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import InvalidConditions
from holdings_performance.request import parse_request
from holdings_performance.service import latest_closes, value_holdings
from holdings_performance.valuation import percent_allocations
from market_data import alpaca
from market_data.alpaca import DataError
from portfolio_risk.service import DataSourceUnavailable

# New York sessions of the two weeks before Monday 2026-12-14.
SESSIONS = [date(2026, 12, day) for day in (1, 2, 3, 4, 7, 8, 9, 10, 11)]
TODAY = date(2026, 12, 14)
LAST = SESSIONS[-1]


class FakeAlpaca:
    """Calendar and raw daily bars; `closes` maps a symbol to {session: close}."""

    def __init__(self, closes, sessions=SESSIONS):
        self.closes = closes
        self.sessions = sessions
        self.calls = []

    def __call__(self, url, params):
        self.calls.append((url, dict(params)))
        if url == alpaca.CALENDAR_URL:
            return json.dumps(
                [
                    {"date": day.isoformat()}
                    for day in self.sessions
                    if params["start"] <= day <= params["end"]
                ]
            )
        bars = {}
        for symbol in params["symbols"].split(","):
            bars[symbol] = [
                {
                    "t": f"{day.isoformat()}T05:00:00Z",
                    "o": close,
                    "h": close,
                    "l": close,
                    "c": close,
                    "v": 1000,
                }
                for day, close in sorted(self.closes.get(symbol, {}).items())
                if str(params["start"])[:10]
                <= day.isoformat()
                <= str(params["end"])[:10]
            ]
        return json.dumps({"bars": bars, "next_page_token": None})


def priced(symbol_closes):
    return {symbol: {LAST: close} for symbol, close in symbol_closes.items()}


def request(portfolios, sectors=None):
    return parse_request(
        json.loads(
            json.dumps({"portfolios": portfolios, "sectors": sectors or {}}),
            parse_float=Decimal,
        )
    )


def portfolio(identifier, name, *holdings):
    return {
        "id": identifier,
        "name": name,
        "holdings": [
            {"symbol": symbol, "quantity": quantity, "averagePrice": price}
            for symbol, quantity, price in holdings
        ],
    }


class ValuationTests(TestCase):
    def value(self, portfolios, closes, sectors=None):
        return value_holdings(request(portfolios, sectors), FakeAlpaca(closes), TODAY)

    def test_values_one_portfolio_with_hand_calculated_amounts(self):
        result = self.value(
            [portfolio("p1", "장기", ("AAA", 10, 50), ("BBB", 2.5, 100.2))],
            priced({"AAA": 60, "BBB": 90.4}),
            {"AAA": "Technology"},
        )

        self.assertEqual(result["asOf"], "2026-12-11")
        (first,) = result["portfolios"]
        # cost 500 + 250.50; value 600 + 226.00
        self.assertEqual(first["totals"]["cost"], Decimal("750.50"))
        self.assertEqual(first["totals"]["marketValue"], Decimal("826.00"))
        self.assertEqual(first["totals"]["unrealizedPnl"], Decimal("75.50"))
        self.assertEqual(first["totals"]["returnPercent"], Decimal("10.06"))
        aaa, bbb = first["holdings"]
        self.assertEqual(
            (aaa["symbol"], aaa["marketValue"], aaa["unrealizedPnl"]),
            ("AAA", Decimal("600.00"), Decimal("100.00")),
        )
        self.assertEqual(aaa["returnPercent"], Decimal("20.00"))
        self.assertEqual(aaa["weightPercent"], Decimal("72.64"))
        self.assertEqual(
            (bbb["unrealizedPnl"], bbb["returnPercent"]),
            (Decimal("-24.50"), Decimal("-9.78")),
        )
        self.assertEqual(
            [row["sector"] for row in first["sectors"]], ["Technology", "미분류"]
        )
        top = first["concentration"]
        self.assertEqual(
            top["topSymbol"], {"symbol": "AAA", "weightPercent": Decimal("72.64")}
        )
        # (600/826)^2 + (226/826)^2
        self.assertEqual(top["symbolHerfindahl"], Decimal("0.6025"))

    def test_consolidation_merges_a_symbol_held_in_two_portfolios(self):
        result = self.value(
            [
                portfolio("p1", "A", ("SPY", 3, 400), ("QQQ", 1, 300)),
                portfolio("p2", "B", ("SPY", 2, 410)),
            ],
            priced({"SPY": 450, "QQQ": 310}),
        )

        consolidated = result["consolidated"]
        spy = next(row for row in consolidated["holdings"] if row["symbol"] == "SPY")
        self.assertEqual(spy["quantity"], Decimal(5))
        self.assertEqual(spy["cost"], Decimal("2020.00"))
        self.assertEqual(spy["averagePrice"], Decimal("404.0000"))
        self.assertEqual(spy["marketValue"], Decimal("2250.00"))
        parts = [p["totals"]["marketValue"] for p in result["portfolios"]]
        self.assertEqual(consolidated["totals"]["marketValue"], sum(parts))
        self.assertEqual(consolidated["totals"]["cost"], Decimal("2320.00"))
        self.assertEqual(len(consolidated["holdings"]), 2)

    def test_an_unpriced_symbol_is_listed_and_left_out_of_the_totals(self):
        result = self.value(
            [portfolio("p1", "A", ("AAA", 10, 50), ("ZZZ", 4, 25))], priced({"AAA": 60})
        )

        (first,) = result["portfolios"]
        self.assertEqual(first["unpriced"], ["ZZZ"])
        self.assertEqual(first["totals"]["cost"], Decimal("600.00"))
        self.assertEqual(first["totals"]["pricedCost"], Decimal("500.00"))
        self.assertEqual(first["totals"]["marketValue"], Decimal("600.00"))
        missing = first["holdings"][-1]
        self.assertEqual(missing["symbol"], "ZZZ")
        self.assertIsNone(missing["price"])
        self.assertIsNone(missing["marketValue"])
        self.assertIsNone(missing["weightPercent"])
        self.assertIsNone(result["consolidated"]["analysisAllocations"])

    def test_an_older_close_is_used_and_marked_stale(self):
        result = self.value(
            [portfolio("p1", "A", ("AAA", 1, 10), ("OLD", 1, 10))],
            {"AAA": {LAST: 11}, "OLD": {SESSIONS[-4]: 12}},
        )

        rows = {row["symbol"]: row for row in result["portfolios"][0]["holdings"]}
        self.assertFalse(rows["AAA"]["stalePrice"])
        self.assertTrue(rows["OLD"]["stalePrice"])
        self.assertEqual(rows["OLD"]["priceDate"], SESSIONS[-4].isoformat())

    def test_analysis_allocations_add_up_to_exactly_one_hundred(self):
        result = self.value(
            [portfolio("p1", "A", ("AAA", 1, 1), ("BBB", 1, 1), ("CCC", 1, 1))],
            priced({"AAA": 1, "BBB": 1, "CCC": 1}),
        )

        weights = [
            row["weightPercent"]
            for row in result["consolidated"]["analysisAllocations"]
        ]
        self.assertEqual(
            sorted(weights), [Decimal("33.33"), Decimal("33.33"), Decimal("33.34")]
        )
        self.assertEqual(sum(weights), Decimal(100))

    def test_percent_allocations_keep_a_tiny_holding_above_zero(self):
        weights = percent_allocations([Decimal(1_000_000), Decimal(1)])

        self.assertEqual(sum(weights), Decimal(100))
        self.assertEqual(min(weights), Decimal("0.01"))

    def test_the_session_in_progress_is_not_requested(self):
        fake = FakeAlpaca(priced({"AAA": 1}))
        as_of, _ = latest_closes(["AAA"], fake, date(2026, 12, 11))

        self.assertEqual(as_of, date(2026, 12, 10))
        ends = [str(params["end"])[:10] for _, params in fake.calls]
        self.assertTrue(all(end <= "2026-12-10" for end in ends))
        bar_calls = [params for url, params in fake.calls if url == alpaca.BARS_URL]
        self.assertEqual({params["adjustment"] for params in bar_calls}, {"raw"})

    def test_large_symbol_lists_are_read_in_batches(self):
        symbols = [f"S{index:03d}" for index in range(120)]
        fake = FakeAlpaca({symbol: {LAST: 1} for symbol in symbols})

        _, quotes = latest_closes(symbols, fake, TODAY)

        self.assertEqual(len(quotes), 120)
        bars = [params for url, params in fake.calls if url == alpaca.BARS_URL]
        self.assertEqual(
            [len(params["symbols"].split(",")) for params in bars], [50, 50, 20]
        )

    def test_a_tiny_holding_keeps_its_entered_price_and_has_no_weights(self):
        result = self.value(
            [portfolio("p", "N", ("AAA", 0.00000001, 100))], priced({"AAA": 100})
        )

        (only,) = result["portfolios"]
        (row,) = only["holdings"]
        self.assertEqual(row["averagePrice"], Decimal("100.0000"))
        self.assertEqual(row["marketValue"], Decimal("0.00"))
        self.assertEqual(
            result["consolidated"]["totals"]["marketValue"], Decimal("0.00")
        )
        self.assertIsNone(result["consolidated"]["analysisAllocations"])

    def test_the_window_counts_back_from_the_valuation_day_over_a_long_weekend(self):
        # Monday 2026-12-14: the valuation day is Friday 12-11, and Friday 11-27 is exactly 14 days before it.
        sessions = [date(2026, 11, 25), date(2026, 11, 27)] + SESSIONS[-1:]
        fake = FakeAlpaca({"OLD": {date(2026, 11, 27): 5}, "NEW": {LAST: 7}}, sessions)

        as_of, quotes = latest_closes(["OLD", "NEW"], fake, TODAY)

        self.assertEqual(as_of, LAST)
        self.assertEqual(quotes["OLD"].day, date(2026, 11, 27))
        self.assertNotIn(date(2026, 11, 25), [quotes[s].day for s in quotes])

    def test_provider_failures_are_not_valuations(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        with self.assertRaises(DataSourceUnavailable):
            value_holdings(
                request([portfolio("p", "A", ("AAA", 1, 1))]), failing, TODAY
            )

    def test_a_calendar_without_sessions_is_unavailable(self):
        with self.assertRaises(DataSourceUnavailable):
            latest_closes(["AAA"], FakeAlpaca({}, sessions=[]), TODAY)


class RequestTests(TestCase):
    def errors(self, payload):
        with self.assertRaises(InvalidConditions) as raised:
            parse_request(json.loads(json.dumps(payload), parse_float=Decimal))
        return {(error.field) for error in raised.exception.errors}

    def test_every_violation_is_reported_under_its_field(self):
        bad = {
            "portfolios": [
                {
                    "id": "p",
                    "name": "",
                    "holdings": [
                        {"symbol": "aaa", "quantity": 0, "averagePrice": "5"},
                        {
                            "symbol": "BBB",
                            "quantity": 1.123456789,
                            "averagePrice": 1.00001,
                        },
                        {"symbol": "CCC", "quantity": True, "averagePrice": 1},
                        {"symbol": "DDD", "quantity": 1, "averagePrice": 1},
                        {"symbol": "DDD", "quantity": 1, "averagePrice": 1},
                    ],
                }
            ],
            "sectors": {"AAA": 3},
        }

        self.assertEqual(
            self.errors(bad),
            {
                "portfolios[0].name",
                "portfolios[0].holdings[0].symbol",
                "portfolios[0].holdings[0].quantity",
                "portfolios[0].holdings[0].averagePrice",
                "portfolios[0].holdings[1].quantity",
                "portfolios[0].holdings[1].averagePrice",
                "portfolios[0].holdings[2].quantity",
                "portfolios[0].holdings[4].symbol",
                "sectors",
            },
        )

    def test_portfolio_and_holding_counts_are_limited(self):
        self.assertEqual(self.errors({"portfolios": []}), {"portfolios"})
        self.assertEqual(self.errors({}), {"portfolios"})
        empty = {"id": "p", "name": "n", "holdings": []}
        self.assertEqual(
            self.errors({"portfolios": [empty]}), {"portfolios[0].holdings"}
        )
        many = {
            "id": "p",
            "name": "n",
            "holdings": [
                {"symbol": f"S{index}", "quantity": 1, "averagePrice": 1}
                for index in range(41)
            ],
        }
        self.assertEqual(
            self.errors({"portfolios": [many]}), {"portfolios[0].holdings"}
        )

    def test_fractional_quantities_and_cent_fractions_are_exact(self):
        parsed = request([portfolio("p", "n", ("AAA", 0.12345678, 12.3456))])

        holding = parsed.portfolios[0].holdings[0]
        self.assertEqual(
            (holding.quantity, holding.average_price),
            (Decimal("0.12345678"), Decimal("12.3456")),
        )


class ValuationServerTests(TestCase):
    @classmethod
    def setUpClass(cls):
        class Handler(AnalysisDemoHandler):
            provider = FakeAlpaca(priced({"AAA": 60}))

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
        request_ = Request(
            self.url + "/holdings-valuation",
            data=json.dumps(body).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        try:
            with urlopen(request_, timeout=5) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            with error:
                return error.code, json.load(error)

    def test_values_holdings_over_http(self):
        status, body = self.post({"portfolios": [portfolio("p", "A", ("AAA", 10, 50))]})

        self.assertEqual(status, 200)
        self.assertEqual(body["consolidated"]["totals"]["marketValue"], 600)
        self.assertEqual(body["portfolios"][0]["id"], "p")

    def test_twenty_full_portfolios_fit_in_one_request(self):
        symbols = [f"S{index:03d}" for index in range(800)]
        full = [
            portfolio(
                f"p{number}",
                f"P{number}",
                *((s, 1.5, 12.3456) for s in symbols[number * 40 : number * 40 + 40]),
            )
            for number in range(20)
        ]
        body = {"portfolios": full, "sectors": {s: "Technology" for s in symbols}}
        self.assertGreater(len(json.dumps(body)), 64 * 1024)

        status, result = self.post(body)

        self.assertEqual(status, 200)
        self.assertEqual(len(result["portfolios"]), 20)
        self.assertEqual(len(result["consolidated"]["holdings"]), 800)

    def test_large_amounts_keep_their_cents_on_the_wire(self):
        raw = Request(
            self.url + "/holdings-valuation",
            data=json.dumps(
                {
                    "portfolios": [
                        portfolio("p", "A", ("AAA", 1000000000000, 1000000000))
                    ]
                }
            ).encode("utf-8"),
            headers={"Content-Type": "application/json"},
        )
        with urlopen(raw, timeout=5) as response:
            text = response.read().decode("utf-8")

        self.assertIn('"cost": 1000000000000000000000.00', text)
        self.assertIn('"marketValue": 60000000000000.00', text)

    def test_invalid_holdings_are_unprocessable(self):
        status, body = self.post({"portfolios": [portfolio("p", "A", ("AAA", -1, 50))]})

        self.assertEqual(
            (status, body["errors"][0]["field"]),
            (422, "portfolios[0].holdings[0].quantity"),
        )

    def test_provider_outage_is_service_unavailable(self):
        def failing(url, params):
            raise DataError("Alpaca HTTP 503")

        self.handler.provider = staticmethod(failing)
        self.addCleanup(
            setattr, self.handler, "provider", FakeAlpaca(priced({"AAA": 60}))
        )

        status, body = self.post({"portfolios": [portfolio("p", "A", ("AAA", 10, 50))]})

        self.assertEqual((status, body["errors"][0]["field"]), (503, "body"))


if __name__ == "__main__":
    main()
