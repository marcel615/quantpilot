from datetime import date
from unittest import TestCase

from conditions.portfolio import resolve_conditions
from market_data.alpaca import BARS_URL, DataError
from portfolio_recommendations.selection import Option, rank
from portfolio_recommendations.service import EXPANDED, recommend
from portfolio_risk.service import DataSourceUnavailable, InsufficientData
from test_portfolio_risk import CONDITIONS, FakeAlpaca, LAST, SESSIONS


class HedgePrices(FakeAlpaca):
    """At day 1 the holding falls 20% and TIP gains 10%. Never use day 20 to select."""

    def __call__(self, url, params):
        if url == BARS_URL and params["adjustment"] == "raw":
            params = {**params, "adjustment": "split"}
        return super().__call__(url, params)

    @staticmethod
    def bar(symbol, index, day):
        close = 100
        if index > 0:
            close = {"GROW": 80, "TIP": 110}.get(symbol, 100)
        if index >= 20 and symbol == "TIP":
            close = 55
        return {
            "t": f"{day.isoformat()}T12:00:00Z",
            "o": close,
            "h": close,
            "l": close,
            "c": close,
            "v": 1000,
        }


def run(provider, minimum=0, symbol="GROW"):
    request = {
        **CONDITIONS,
        "symbols": [symbol],
        "weights": {"mode": "AUTO", "minimumWeightPercent": minimum},
    }
    today = date(2025, 5, 1)
    return recommend(resolve_conditions(request, today), provider, today)


class ProfileTests(TestCase):
    def test_profiles_rank_both_axes_and_preserve_ties(self):
        # (return, protection) ranks are (1,5), (2,2), (3,3), (4,4), (5,1).
        options = [
            Option(s, 10, r, d)
            for s, r, d in [
                ("A", 5, 1),
                ("B", 4, 4),
                ("C", 3, 3),
                ("D", 2, 2),
                ("E", 1, 5),
            ]
        ]
        self.assertEqual([p.option.symbol for p in rank(options)], ["A", "B", "E"])
        ties = [Option("Z", 10, 1, 1), Option("A", 15, 1, 1), Option("A", 10, 1, 1)]
        for p in rank(ties):
            self.assertEqual(p.option, ties[-1])
            self.assertEqual((p.return_rank, p.drawdown_rank), (1, 1))

    def test_same_rules_for_both_pools_and_frozen_out_of_sample_results(self):
        provider = HedgePrices()
        report = run(provider)
        self.assertEqual(report["status"], "OK")
        self.assertEqual(
            report["pools"],
            [
                {"size": 35, "available": 35, "qualified": 0},
                {"size": 50, "available": 50, "qualified": 3},
            ],
        )
        self.assertEqual(report["selectionPeriod"]["returnDays"], 19)
        self.assertEqual(report["validationPeriod"]["returnDays"], 5)
        self.assertEqual(
            report["selectionPeriod"]["endDate"],
            report["validationPeriod"]["startDate"],
        )
        self.assertEqual(len(report["recommendations"]), 3)
        for pick in report["recommendations"]:
            self.assertEqual((pick["symbol"], pick["weightPercent"]), ("TIP", 20))
            self.assertAlmostEqual(
                pick["selection"]["metrics"]["cumulativeReturn"], -0.14
            )
            self.assertAlmostEqual(
                pick["selection"]["versusMatchedCash"]["maxDrawdownPoints"], -2
            )
            self.assertAlmostEqual(
                pick["validation"]["metrics"]["cumulativeReturn"], -0.10
            )
            self.assertEqual(pick["longTerm"][0]["cumulativeReturn"], 0.1)
        self.assertEqual(sum(url == BARS_URL for url, _ in provider.calls), 4)

    def test_missing_validation_cannot_change_selection_or_force_reselection(self):
        reference = run(HedgePrices())
        missing = run(HedgePrices(skipped=[("TIP", SESSIONS[20])]))
        for old, new in zip(
            reference["recommendations"], missing["recommendations"], strict=True
        ):
            self.assertEqual({**old, "validation": None}, new)

    def test_validation_prices_cannot_change_selection(self):
        class Reversal(HedgePrices):
            @staticmethod
            def bar(symbol, index, day):
                return HedgePrices.bar(symbol, min(index, 19), day)

        original = run(HedgePrices())
        changed = run(Reversal())
        for old, new in zip(
            original["recommendations"], changed["recommendations"], strict=True
        ):
            self.assertNotEqual(old["validation"], new["validation"])
            self.assertEqual({**old, "validation": new["validation"]}, new)

    def test_minimum_and_incomplete_candidates(self):
        self.assertEqual(
            run(HedgePrices(), 90)["recommendations"][0]["weightPercent"], 10
        )
        self.assertEqual(run(HedgePrices(), 91)["status"], "NO_MATCH")
        self.assertEqual(
            run(HedgePrices(skipped=[("TIP", SESSIONS[1])]))["status"], "NO_MATCH"
        )
        missing = [(symbol, SESSIONS[1]) for symbol in EXPANDED]
        report = run(HedgePrices(skipped=missing))
        self.assertEqual(report["status"], "INSUFFICIENT_DATA")
        self.assertEqual(report["recommendations"], [])
        self.assertEqual(run(HedgePrices(), symbol="TIP")["pools"][1]["available"], 49)

    def test_no_gain_over_cash_is_not_a_match_and_provider_errors_are_distinct(self):
        self.assertEqual(run(FakeAlpaca())["status"], "NO_MATCH")
        with self.assertRaises(InsufficientData):
            run(HedgePrices(skipped=[("GROW", LAST)]))

        def unavailable(url, params):
            if "TIP" in params.get("symbols", ""):
                raise DataError("failed")
            return HedgePrices()(url, params)

        with self.assertRaises(DataSourceUnavailable):
            run(unavailable)
