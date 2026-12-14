from decimal import Decimal
from unittest import TestCase

from conditions.portfolio import InvalidConditions
from holdings_performance.rebalancing import rebalance
from portfolio_risk.service import InsufficientData
from test_holdings_performance import (
    FakeAlpaca,
    LAST,
    SESSIONS,
    TODAY,
    portfolio,
    priced,
)


def compare(target, contribution=100, withdrawal=200, prices=None):
    return rebalance(
        {
            "portfolio": portfolio("p1", "actual", ("AAA", 8, 50), ("BBB", 2, 150)),
            "targets": target,
            "contribution": contribution,
            "withdrawal": withdrawal,
        },
        FakeAlpaca(
            prices
            if prices is not None
            else priced({"AAA": 100, "BBB": 100, "CCC": 10})
        ),
        TODAY,
    )


class RebalancingTests(TestCase):
    def test_four_modes_against_hand_calculated_transactions(self):
        result = compare({"AAA": 50, "BBB": 50})
        self.assertEqual(result["asOf"], LAST.isoformat())
        trade, buy, mixed, withdraw = result["scenarios"]
        for report, cash, target_reached, expected in [
            (trade, 0, True, [(0, 300, 150), (300, 0, 0)]),
            (buy, 0, False, [(0, 0, 0), (100, 0, 0)]),
            (mixed, 0, True, [(0, 250, 125), (350, 0, 0)]),
            (withdraw, 200, True, [(0, 400, 200), (200, 0, 0)]),
        ]:
            self.assertEqual(report["cashRaised"], cash)
            self.assertEqual(report["targetReached"], target_reached)
            self.assertEqual(
                [
                    (row["buyAmount"], row["sellAmount"], row["realizedPnl"])
                    for row in report["rows"]
                ],
                expected,
            )
        self.assertEqual(buy["additionalContribution"], 500)
        self.assertEqual(buy["rows"][0]["afterWeightPercent"], Decimal("72.73"))

    def test_exact_contribution_and_insufficient_cash(self):
        _, buy, mixed, withdraw = compare({"AAA": 50, "BBB": 50}, 600, 1300)[
            "scenarios"
        ]
        self.assertTrue(buy["targetReached"])
        self.assertEqual(buy["additionalContribution"], 0)
        self.assertEqual(buy["rows"], mixed["rows"])
        self.assertEqual(withdraw["cashRaised"], 1000)
        self.assertEqual(withdraw["cashShortfall"], 300)
        self.assertFalse(withdraw["targetReached"])
        self.assertTrue(
            all(row["afterWeightPercent"] is None for row in withdraw["rows"])
        )
        self.assertEqual(withdraw["rows"][1]["realizedPnl"], -100)

    def test_buy_only_cannot_remove_an_existing_holding(self):
        _, buy, mixed, _ = compare({"BBB": 50, "CCC": 50})["scenarios"]
        self.assertIsNone(buy["additionalContribution"])
        self.assertFalse(buy["targetReached"])
        self.assertEqual(buy["rows"][0]["sellAmount"], 0)
        self.assertEqual(mixed["rows"][0]["sellAmount"], 800)

    def test_missing_quote_for_new_target_and_stale_price_are_distinguished(self):
        with self.assertRaises(InsufficientData):
            compare({"CCC": 100}, prices=priced({"AAA": 10, "BBB": 10}))
        result = compare(
            {"AAA": 100}, prices={"AAA": {LAST: 10}, "BBB": {SESSIONS[-2]: 10}}
        )
        self.assertEqual(result["staleSymbols"], ["BBB"])

    def test_invalid_decimal_amount_or_target_is_rejected(self):
        with self.assertRaises(InvalidConditions):
            compare({"AAA": 50, "BBB": 49}, contribution=Decimal("1.001"))

    def test_fractional_liquidation_never_sells_more_than_the_position(self):
        for quantity, expected_loss in [
            (Decimal("0.000051"), Decimal("-509.99")),
            (Decimal("0.000049"), Decimal("-490.00")),
        ]:
            with self.subTest(quantity=quantity):
                result = rebalance(
                    {
                        "portfolio": portfolio(
                            "p1", "actual", ("AAA", quantity, 10_000_000)
                        ),
                        "targets": {"BBB": 100},
                        "contribution": 10,
                        "withdrawal": 1,
                    },
                    FakeAlpaca(priced({"AAA": 100, "BBB": 10})),
                    TODAY,
                )
                trade, buy, _, withdraw = result["scenarios"]
                self.assertEqual(trade["rows"][0]["realizedPnl"], expected_loss)
                self.assertEqual(withdraw["rows"][0]["realizedPnl"], expected_loss)
                self.assertFalse(buy["targetReached"])
                self.assertIsNone(buy["additionalContribution"])

    def test_additional_contribution_rounds_up_the_net_cash_shortage(self):
        result = rebalance(
            {
                "portfolio": portfolio("p1", "actual", ("AAA", Decimal("0.000051"), 1)),
                "targets": {"AAA": 50, "BBB": 50},
                "contribution": 0,
                "withdrawal": 0,
            },
            FakeAlpaca(priced({"AAA": 100, "BBB": 10})),
            TODAY,
        )
        self.assertEqual(
            result["scenarios"][1]["additionalContribution"], Decimal("0.01")
        )
