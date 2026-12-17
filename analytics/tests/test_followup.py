from datetime import UTC, date, datetime, timedelta
from decimal import Decimal
from http.server import ThreadingHTTPServer
import json
from threading import Thread
from unittest import TestCase, main
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.request import Request as HttpRequest, urlopen

from analysis_service.http import AnalysisDemoHandler
from conditions.portfolio import InvalidConditions
from market_data import alpaca
from portfolio_followup.request import parse_request
from portfolio_followup.service import follow_up
from portfolio_risk.service import InsufficientData

NOW = datetime(2026, 12, 14, 15, 0, tzinfo=UTC)  # Monday; the latest completed session is Friday 2026-12-11


def weekdays(first: date, last: date) -> list[date]:
    days = [first + timedelta(days=offset) for offset in range((last - first).days + 1)]
    return [day for day in days if day.weekday() < 5]


SESSIONS = weekdays(date(2026, 11, 2), date(2026, 12, 11))
FRIDAY = date(2026, 11, 6)
# Mondays 2026-11-09 12:00 and 21:00 UTC lie on either side of the 16:00 New York close of that Monday
# (New York is UTC-5 after the clocks change on 2026-11-01).
DURING_MONDAY = "2026-11-09T17:00:00Z"
AFTER_MONDAY_CLOSE = "2026-11-09T21:00:00Z"


class FakeAlpaca:
    """Calendar with closing times and daily bars; `closes[adjustment][symbol]` maps a session to its close."""

    def __init__(self, closes, sessions=SESSIONS):
        self.closes = closes
        self.sessions = sessions
        self.calls = []

    def __call__(self, url, params):
        self.calls.append((url, dict(params)))
        if url == alpaca.CALENDAR_URL:
            return json.dumps(
                [
                    {"date": day.isoformat(), "open": "09:30", "close": "16:00"}
                    for day in self.sessions
                    if params["start"] <= day <= params["end"]
                ]
            )
        series = self.closes[params["adjustment"]]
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
                for day, close in sorted(series.get(symbol, {}).items())
                if str(params["start"])[:10] <= day.isoformat() <= str(params["end"])[:10]
            ]
        return json.dumps({"bars": bars, "next_page_token": None})


def linear(first, step=1, dip=None):
    """One close per session: `first`, then +`step` per session after the base session 2026-11-06."""
    result = {}
    for day in SESSIONS:
        offset = sum(1 for other in SESSIONS if FRIDAY < other <= day)
        if day >= FRIDAY:
            result[day] = first + step * offset
    if dip is not None:
        offset, value = dip
        result[[day for day in SESSIONS if day > FRIDAY][offset - 1]] = value
    return result


def prices(**symbols):
    """The same closes for the raw and the split-adjusted mode."""
    return {"raw": symbols, "split": symbols}


def payload(**changes):
    body = {
        "basis": "WEIGHT",
        "before": [
            {"symbol": "AAA", "weightPercent": 50},
            {"symbol": "BBB", "weightPercent": 50},
        ],
        "after": [{"symbol": "AAA", "weightPercent": 100}],
        "changedAt": DURING_MONDAY,
        "until": None,
    }
    body.update(changes)
    return json.loads(json.dumps(body), parse_float=Decimal)


def run(body, fake, now=NOW):
    return follow_up(parse_request(body, now), fake, now)


class WeightComparisonTests(TestCase):
    def setUp(self):
        # AAA rises by 1 per session from 100 and falls back to 100 on the 12th session; BBB stays at 100.
        self.fake = FakeAlpaca(
            prices(AAA=linear(100, dip=(12, 100)), BBB=linear(100, step=0)),
        )

    def test_buy_and_hold_values_match_hand_calculation(self):
        result = run(payload(), self.fake)

        # The last close at or before Monday noon is Friday's, so the comparison starts there and ends Friday 12-11.
        self.assertEqual(result["baseDate"], "2026-11-06")
        self.assertEqual(result["endDate"], "2026-12-11")
        self.assertEqual(result["endReason"], "LATEST")
        self.assertEqual(result["tradingDays"], 26)
        self.assertEqual(result["returnDays"], 25)
        # AAA ends at 125. Keeping 50/50 gives 0.5 * 1.25 + 0.5 and moving everything into AAA gives 1.25.
        self.assertAlmostEqual(result["kept"]["metrics"]["cumulativeReturn"], 0.125)
        self.assertAlmostEqual(result["changed"]["metrics"]["cumulativeReturn"], 0.25)
        self.assertAlmostEqual(result["difference"]["cumulativeReturnPoints"], 12.5)
        # The fall from 111 to 100 on the 12th session: 1 - 1.00 / 1.11 for AAA, 1 - 1.0 / 1.055 for the mix.
        self.assertAlmostEqual(
            result["changed"]["metrics"]["maxDrawdown"]["value"], 1 - 100 / 111
        )
        self.assertAlmostEqual(
            result["kept"]["metrics"]["maxDrawdown"]["value"], 1 - 1.0 / 1.055
        )
        self.assertEqual(result["kept"]["baseValue"], None)
        self.assertEqual(result["netTrade"], None)
        self.assertEqual(result["values"][0], {"date": "2026-11-06", "kept": Decimal("100.0000"), "changed": Decimal("100.0000")})
        self.assertEqual(result["values"][-1]["changed"], Decimal("125.0000"))
        self.assertEqual(result["values"][-1]["kept"], Decimal("112.5000"))
        self.assertEqual(
            [item["symbol"] for item in result["kept"]["positions"]], ["AAA", "BBB"]
        )

    def test_a_change_after_the_close_starts_from_that_close(self):
        result = run(payload(changedAt=AFTER_MONDAY_CLOSE), self.fake)

        self.assertEqual(result["baseDate"], "2026-11-09")
        one_before = run(payload(changedAt="2026-11-09T20:59:59Z"), self.fake)
        self.assertEqual(one_before["baseDate"], "2026-11-06")

    def test_the_next_change_ends_the_comparison_and_later_prices_do_not_matter(self):
        # The next change was made on Monday 2026-12-07 after the close, so that session closes the window.
        body = payload(until="2026-12-07T21:30:00Z")
        first = run(body, self.fake)
        self.assertEqual(first["endDate"], "2026-12-07")
        self.assertEqual(first["endReason"], "NEXT_CHANGE")
        self.assertEqual(first["returnDays"], 21)

        later = linear(100, dip=(12, 100))
        later.update({day: 7 for day in SESSIONS if day > date(2026, 12, 7)})
        shifted = FakeAlpaca(prices(AAA=later, BBB=linear(100, step=0)))
        second = run(body, shifted)
        self.assertEqual(first, second)

    def test_closes_before_the_base_session_are_never_read(self):
        run(payload(), self.fake)

        asked = [
            call[1]["start"][:10]
            for call in self.fake.calls
            if call[0] == alpaca.BARS_URL
        ]
        self.assertTrue(asked)
        self.assertTrue(all(start >= "2026-11-06" for start in asked))

    def test_too_few_sessions_after_the_change_cannot_be_compared(self):
        with self.assertRaises(InsufficientData) as caught:
            run(payload(changedAt="2026-12-04T17:00:00Z"), self.fake)

        self.assertEqual([error.field for error in caught.exception.errors], ["period"])

    def test_a_change_made_today_has_no_completed_session_after_it(self):
        with self.assertRaises(InsufficientData) as caught:
            run(payload(changedAt="2026-12-14T14:00:00Z"), self.fake)

        self.assertIn("완료된 거래일", caught.exception.errors[0].message)

    def test_a_symbol_without_closes_is_named_by_its_field(self):
        fake = FakeAlpaca(prices(AAA=linear(100), BBB={}))

        with self.assertRaises(InsufficientData) as caught:
            run(payload(), fake)

        self.assertEqual(
            [error.field for error in caught.exception.errors], ["before[1].symbol"]
        )


class QuantityComparisonTests(TestCase):
    def test_weights_come_from_the_unadjusted_close_of_the_base_session(self):
        # AAA split 2:1 after the change: its adjusted history is halved, but 1 unit was worth 200 on the base day.
        raw = {"AAA": linear(200, step=2), "BBB": linear(100, step=0)}
        split = {"AAA": linear(100, step=1), "BBB": linear(100, step=0)}
        fake = FakeAlpaca({"raw": raw, "split": split})
        body = payload(
            basis="QUANTITY",
            before=[
                {"symbol": "AAA", "quantity": 1},
                {"symbol": "BBB", "quantity": 1},
            ],
            after=[
                {"symbol": "AAA", "quantity": 1},
                {"symbol": "BBB", "quantity": 2},
            ],
        )

        result = run(body, fake)

        # Before: 200 + 100 = 300 (AAA 2/3, BBB 1/3). After: 200 + 200 = 400 (half each).
        self.assertEqual(
            result["kept"]["positions"],
            [
                {"symbol": "AAA", "weightPercent": Decimal("66.67")},
                {"symbol": "BBB", "weightPercent": Decimal("33.33")},
            ],
        )
        self.assertEqual(result["kept"]["baseValue"], Decimal("300.00"))
        self.assertEqual(result["changed"]["baseValue"], Decimal("400.00"))
        self.assertEqual(result["netTrade"], Decimal("100.00"))
        # AAA ends at 1.25 times its base close: kept 2/3 * 1.25 + 1/3, changed 1/2 * 1.25 + 1/2.
        self.assertAlmostEqual(result["kept"]["metrics"]["cumulativeReturn"], 2 / 3 * 1.25 + 1 / 3 - 1)
        self.assertAlmostEqual(result["changed"]["metrics"]["cumulativeReturn"], 0.125)
        self.assertEqual(result["kept"]["endValue"], Decimal("350.00"))
        self.assertEqual(result["kept"]["profitLoss"], Decimal("50.00"))
        self.assertEqual(result["changed"]["profitLoss"], Decimal("50.00"))

    def test_a_missing_base_close_is_a_shortage_of_that_symbol(self):
        raw = {"AAA": linear(100), "BBB": {}}
        split = {"AAA": linear(100), "BBB": linear(100)}
        body = payload(
            basis="QUANTITY",
            before=[{"symbol": "AAA", "quantity": 1}, {"symbol": "BBB", "quantity": 1}],
            after=[{"symbol": "AAA", "quantity": 2}],
        )

        with self.assertRaises(InsufficientData) as caught:
            run(body, FakeAlpaca({"raw": raw, "split": split}))

        self.assertEqual(
            [error.field for error in caught.exception.errors], ["before[1].symbol"]
        )


class RequestTests(TestCase):
    def errors(self, body):
        with self.assertRaises(InvalidConditions) as caught:
            parse_request(body, NOW)
        return [(error.field, error.message) for error in caught.exception.errors]

    def test_reports_every_violation_with_its_position(self):
        found = self.errors(
            payload(
                basis="WEIGHT",
                before=[{"symbol": "aaa", "weightPercent": 50}],
                after=[
                    {"symbol": "AAA", "weightPercent": 60},
                    {"symbol": "AAA", "weightPercent": 40},
                ],
                changedAt="2026-12-14",
                until=5,
            )
        )

        fields = [field for field, _ in found]
        self.assertEqual(
            fields, ["before[0].symbol", "after[1].symbol", "changedAt", "until"]
        )

    def test_weights_must_total_one_hundred_and_quantities_must_be_positive(self):
        self.assertEqual(
            [
                field
                for field, _ in self.errors(
                    payload(before=[{"symbol": "AAA", "weightPercent": 90}])
                )
            ],
            ["before"],
        )
        self.assertEqual(
            [
                field
                for field, _ in self.errors(
                    payload(
                        basis="QUANTITY",
                        before=[{"symbol": "AAA", "quantity": 0}],
                        after=[{"symbol": "AAA", "quantity": "2"}],
                    )
                )
            ],
            ["before[0].quantity", "after[0].quantity"],
        )

    def test_identical_compositions_and_future_times_are_rejected(self):
        same = [{"symbol": "AAA", "weightPercent": 100}]
        self.assertEqual(
            [field for field, _ in self.errors(payload(before=same, after=same))], ["after"]
        )
        self.assertEqual(
            [field for field, _ in self.errors(payload(changedAt="2026-12-14T15:00:01Z"))],
            ["changedAt"],
        )
        self.assertEqual(
            [field for field, _ in self.errors(payload(until=DURING_MONDAY))], ["until"]
        )

    def test_nanosecond_instants_of_the_backend_are_accepted(self):
        request = parse_request(payload(changedAt="2026-11-09T17:00:00.123456789Z"), NOW)

        self.assertEqual(request.changed_at.microsecond, 123456)


class FixedClock(datetime):
    @classmethod
    def now(cls, tz=None):
        return NOW


class HttpTests(TestCase):
    def call(self, body, fake):
        class Handler(AnalysisDemoHandler):
            def price_reader(self):
                return fake

        with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            thread = Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                request = HttpRequest(
                    f"http://127.0.0.1:{server.server_port}/portfolio-followup",
                    data=json.dumps(body, default=float).encode(),
                    headers={"Content-Type": "application/json"},
                )
                with patch("analysis_service.http.datetime", FixedClock):
                    with urlopen(request, timeout=5) as response:
                        return response.status, json.load(response)
            finally:
                server.shutdown()
                thread.join(timeout=2)

    def test_serves_the_comparison_over_http(self):
        fake = FakeAlpaca(prices(AAA=linear(100), BBB=linear(100, step=0)))

        status, body = self.call(payload(), fake)

        self.assertEqual(status, 200)
        self.assertEqual(body["baseDate"], "2026-11-06")
        self.assertAlmostEqual(body["difference"]["cumulativeReturnPoints"], 12.5)
        self.assertEqual(body["values"][-1]["changed"], 125.0)

    def test_a_shortage_of_sessions_is_409_with_the_period_field(self):
        fake = FakeAlpaca(prices(AAA=linear(100), BBB=linear(100, step=0)))

        with self.assertRaises(HTTPError) as caught:
            self.call(payload(changedAt="2026-12-04T17:00:00Z"), fake)

        with caught.exception as response:
            self.assertEqual(response.code, 409)
            self.assertEqual(json.load(response)["errors"][0]["field"], "period")

    def test_rejects_an_invalid_body_with_422(self):
        with self.assertRaises(HTTPError) as caught:
            self.call({"basis": "NOPE"}, FakeAlpaca(prices()))

        with caught.exception as response:
            self.assertEqual(response.code, 422)
            fields = [error["field"] for error in json.load(response)["errors"]]
            self.assertIn("basis", fields)


if __name__ == "__main__":
    main()
