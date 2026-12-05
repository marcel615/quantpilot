"""Run the production CLI entry points in isolated processes against synthetic HTTP."""

import csv
from fractions import Fraction
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest

from provider_fixture import DOWNSIDE_DAYS, FIXTURE_KEY, FIXTURE_SECRET, MARKET_DAYS, Provider


ROOT = Path(__file__).resolve().parents[1]
MARKET = ("market_data", "--symbols", "NVDA", "SPY", "--start", MARKET_DAYS[0],
          "--end", MARKET_DAYS[-1], "--save")
PREDICT = ("forecast", "predict", "--history-start", "2024-12-01", "--as-of", "2025-01-02")
DOWNSIDE = ("downside", "--candidates", "SPY", "--end", DOWNSIDE_DAYS[-1])
STANDALONE = ("downside", "--standalone-performance", "--candidates", "SPY", "GLD", "IEF",
              "--end", "2024-02-29")

# Set only the provider addresses and then execute the real module as python -m would.
BOOTSTRAP = """
import runpy
import sys

root, port, module, *args = sys.argv[1:]
sys.path.insert(0, root)
from market_data import alpaca

origin = "http://127.0.0.1:" + port
alpaca.CALENDAR_URL = origin + "/v2/calendar"
alpaca.BARS_URL = origin + "/v2/stocks/bars"
sys.argv = [module, *args]
runpy.run_module(module, run_name="__main__", alter_sys=True)
"""


class RuntimeVerification(unittest.TestCase):
    def setUp(self):
        self.project = Path(self.enterContext(TemporaryDirectory(prefix="quantpilot-runtime-")))
        self.root = self.project / "analytics"
        for name in ("market_data", "forecast", "downside"):
            shutil.copytree(ROOT / name, self.root / name, ignore=shutil.ignore_patterns("__pycache__"))
        self.env = {
            key: value for key, value in os.environ.items()
            if key.upper() in {"SYSTEMROOT", "WINDIR", "TEMP", "TMP", "TMPDIR", "PATH"}
        }
        self.env.update(APCA_API_KEY_ID=FIXTURE_KEY, APCA_API_SECRET_KEY=FIXTURE_SECRET, NO_PROXY="*")

    def test_market_cli_reads_root_env(self):
        self.env.pop("APCA_API_KEY_ID")
        self.env.pop("APCA_API_SECRET_KEY")
        env_file = self.project / ".env"
        env_file.write_text(f"APCA_API_KEY_ID={FIXTURE_KEY}\n", encoding="utf-8")

        provider = Provider("market")
        with provider.serve() as port:
            self.cli(port, *MARKET, code=1, reason="APCA_API_SECRET_KEY in the project root .env")
            env_file.write_text(
                f"APCA_API_KEY_ID={FIXTURE_KEY}\nAPCA_API_SECRET_KEY={FIXTURE_SECRET}\n", encoding="utf-8",
            )
            self.env["APCA_API_KEY_ID"] = FIXTURE_KEY
            self.cli(port, *MARKET, code=1, reason="APCA_API_SECRET_KEY in the shell environment")
            self.env.pop("APCA_API_KEY_ID")
            legacy_file = self.root / ".env"
            legacy_file.write_text(f"APCA_API_KEY_ID={FIXTURE_KEY}\n", encoding="utf-8")
            self.cli(port, *MARKET, code=1, reason="APCA_API_SECRET_KEY in analytics/.env")
            legacy_file.unlink()
            self.cli(port, *MARKET)
        self.assertTrue(provider.calls)

    def cli(self, port, *args, code=0, reason=None):
        result = subprocess.run(
            [sys.executable, "-IB", "-X", "utf8", "-c", BOOTSTRAP, str(self.root), str(port), *args],
            cwd=self.root, env=self.env, capture_output=True, encoding="utf-8", timeout=30,
        )
        self.assertEqual(result.returncode, code, (args[:2], result.stderr or result.stdout))
        if reason is not None:
            self.assertIn(reason, result.stderr)
        return result.stdout

    def request_dir(self):
        directories = list((self.root / ".local" / "market-data").iterdir())
        self.assertEqual(len(directories), 1)
        return directories[0]

    def current(self):
        request = self.request_dir()
        return request / (request / "latest").read_text(encoding="utf-8").strip()

    def observe(self, **values):
        print(json.dumps({"case": self._testMethodName, **values}, sort_keys=True), flush=True)

    def test_standalone_price_performance(self):
        class StandaloneProvider(Provider):
            days = ("2019-02-28", "2021-03-01", "2023-06-01", "2024-02-29", "2024-03-01")
            omitted_utc = {"GLD": "2019-03-01T00:00:00Z", "IEF": "2023-06-02T00:00:00Z"}

            def __init__(self):
                super().__init__("market")
                self.days = type(self).days

            def bar(self, symbol, day, mode):
                bar = super().bar(symbol, day, mode)
                price = (100, 120, 90, 108, 1 if self.change_future else 500)[self.days.index(day)]
                bar.update(o=price, h=price, l=price, c=price)
                return bar

            def response(self, path, query):
                status, payload = super().response(path, query)
                if path == "/v2/stocks/bars" and status == 200:
                    for symbol, bars in payload["bars"].items():
                        bars[:] = [bar for bar in bars if bar["t"] != self.omitted_utc.get(symbol)]
                return status, payload

        provider = StandaloneProvider()
        with provider.serve() as port:
            report = json.loads(self.cli(port, *STANDALONE))
            provider.change_future = True
            self.assertEqual(report, json.loads(self.cli(port, *STANDALONE)))
            self.assertTrue(all(query["end"].startswith("2024-02-29")
                                for _, query, _ in provider.calls))
            missing = json.loads(self.cli(
                port, "downside", "--standalone-performance", "--candidates", "IEF",
                "--end", "2024-02-29", code=1,
            ))
            self.assertEqual(missing["status"], "insufficient_data")

        self.assertEqual(report["status"], "partial_data")
        three, five = (report["windows"][window] for window in ("3y", "5y"))
        self.assertEqual((three["requested_start"], three["first_session"], three["expected_sessions"]),
                         ("2021-02-28", "2021-03-01", 3))
        self.assertEqual((five["requested_start"], five["first_session"], five["expected_sessions"]),
                         ("2019-02-28", "2019-02-28", 4))
        self.assertEqual(three["candidates"]["SPY"]["metrics"],
                         {"cumulative_return": -0.1, "maximum_drawdown": 0.25})
        self.assertEqual(five["candidates"]["SPY"]["metrics"],
                         {"cumulative_return": 0.08, "maximum_drawdown": 0.25})
        self.assertEqual(three["candidates"]["GLD"]["status"], "available")
        self.assertIsNone(five["candidates"]["GLD"]["metrics"])
        self.assertEqual(five["candidates"]["GLD"]["missing_dates"], ["2019-02-28"])
        self.assertEqual(three["candidates"]["IEF"]["missing_dates"], ["2023-06-01"])
        self.observe(status=report["status"], three_year=three["candidates"]["SPY"]["metrics"],
                     five_year=five["candidates"]["SPY"]["metrics"])

    def test_market_publication_and_repeatability(self):
        provider = Provider("market")
        with provider.serve() as port:
            self.assertIn("Validated 4 rows", self.cli(port, *MARKET))
            first = self.current()
            data = (first / "prices.csv").read_bytes()
            rows = list(csv.DictReader(data.decode("utf-8").splitlines()))
            self.assertEqual(
                [(r["symbol"], r["trade_date"], r["currency"], r["close_raw"], r["close_split"],
                  r["volume_raw"], r["volume_split"]) for r in rows],
                [("NVDA", MARKET_DAYS[0], "USD", "1000", "100", "100", "1000"),
                 ("NVDA", MARKET_DAYS[1], "USD", "110", "110", "1000", "1000"),
                 ("SPY", MARKET_DAYS[0], "USD", "100", "100", "1000", "1000"),
                 ("SPY", MARKET_DAYS[1], "USD", "100", "100", "1000", "1000")],
            )
            self.assertEqual(
                set(path.name for path in first.iterdir()),
                {"calendar.json", "raw.json", "split.json", "prices.csv", "metadata.json"},
            )
            self.assertEqual(json.loads((first / "metadata.json").read_text())["row_count"], 4)
            calls = provider.calls.copy()
            self.assertEqual(
                [(q.get("adjustment"), q.get("page_token"), status) for _, q, status in calls],
                [(None, None, 200), ("raw", None, 200), ("raw", "page-two", 200),
                 ("split", None, 200), ("split", "page-two", 200)],
            )
            self.cli(port, *MARKET)
            second = self.current()
            self.assertNotEqual(first, second)
            self.assertEqual((second / "prices.csv").read_bytes(), data)
        self.observe(exit=0, rows=len(rows), csv_sha256=hashlib.sha256(data).hexdigest(), requests=len(calls))

    def test_market_rejected_input_fetch_and_publication(self):
        provider = Provider("market")
        with provider.serve() as port:
            invalid = ("market_data", "--symbols", "SPY", "SPY", *MARKET[4:])
            self.cli(port, *invalid, code=1, reason="Each requested symbol must be unique")
            self.assertEqual(provider.calls, [])
            self.assertFalse((self.root / ".local").exists())

            self.cli(port, *MARKET)
            original = self.current()
            artifacts = {path.name: path.read_bytes() for path in original.iterdir()}
            provider.fail_second_page = True
            self.cli(port, *MARKET, code=1, reason="split page 2: Alpaca HTTP 503")
            self.assertEqual(provider.calls[-1][2], 503)
            self.assertEqual(self.current(), original)
            self.assertEqual(set(self.request_dir().iterdir()), {original, self.request_dir() / "latest"})

            provider.fail_second_page = False
            provider.calls.clear()
            pointer = self.request_dir() / "latest"
            saved = pointer.read_bytes()
            pointer.unlink()
            pointer.mkdir()
            try:
                self.cli(port, *MARKET, code=1, reason="latest")
                self.assertEqual([status for _, _, status in provider.calls], [200] * 5)
                self.assertTrue(pointer.is_dir())
                self.assertEqual(set(self.request_dir().iterdir()), {original, pointer})
            finally:
                pointer.rmdir()
                pointer.write_bytes(saved)
            self.assertEqual(self.current(), original)
            self.assertEqual({path.name: path.read_bytes() for path in original.iterdir()}, artifacts)
        self.observe(invalid_exit=1, fetch_exit=1, provider_status=503, publish_exit=1, preserved=True)

    def test_forecast_model_and_as_of_prediction(self):
        provider = Provider("forecast")
        with provider.serve() as port:
            train = json.loads(self.cli(port, "forecast", "train"))
            path = self.root / ".local" / "forecast" / "model.json"
            self.assertEqual(Path(train["model_path"]), path)
            saved = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual(train["input"]["row_count"], 504)
            # 188/23/41 sessions. Both symbols lose the boundary target in every
            # period, and training also loses the first 20 sessions to warm-up.
            self.assertEqual(train["counts"], {"train": 334, "validation": 44, "evaluation": 80})
            self.assertEqual(sum(train["excluded"].values()) + sum(train["counts"].values()), 504)
            # Constant split closes imply zero targets, zero MAE and the smallest-alpha tie-break.
            self.assertEqual((train["baseline_mae"], train["ridge_mae"], train["selected_alpha"]),
                             (0.0, 0.0, 0.01))
            self.assertEqual(saved["input"]["sha256"], train["input"]["sha256"])
            repeated = json.loads(self.cli(port, "forecast", "train"))
            self.assertEqual(repeated["input"]["sha256"], train["input"]["sha256"])
            self.assertEqual(json.loads(path.read_text(encoding="utf-8"))["model"], saved["model"])

            provider.calls.clear()
            expected = [{"symbol": symbol, "trade_date": "2025-01-02", "expected_return": 0.0}
                        for symbol in ("NVDA", "SPY")]
            predict = json.loads(self.cli(port, *PREDICT))
            self.assertEqual(predict["predictions"], expected)
            self.assertTrue(provider.calls)
            self.assertTrue(all(q["end"].split("T")[0] == "2025-01-02" for _, q, _ in provider.calls))
            provider.change_future = True
            changed = json.loads(self.cli(port, *PREDICT))
            self.assertEqual(changed["predictions"], expected)
            self.assertEqual(changed["input"]["sha256"], predict["input"]["sha256"])

            provider.extra_day = True
            self.cli(port, *PREDICT, code=1, reason="unexpected trading day")
            self.assertEqual(json.loads(path.read_text(encoding="utf-8"))["model"], saved["model"])
        self.observe(rows=504, counts=train["counts"], mae=0, alpha=0.01, predicted=expected, future_row_exit=1)

    def test_downside_report_matches_independent_calculation(self):
        provider = Provider("downside")
        with provider.serve() as port:
            report = json.loads(self.cli(port, *DOWNSIDE))
            validation = report["validation"]
            self.assertEqual(report["selection_end"], DOWNSIDE_DAYS[1])
            self.assertEqual(validation["first_return_date"], DOWNSIDE_DAYS[2])
            self.assertEqual(validation["last_return_date"], DOWNSIDE_DAYS[3])
            self.assertEqual((report["status"], validation["downside_days"]), ("insufficient_sample", 2))
            self.assertFalse(report["validation_sample_sufficient"])
            self.assertAlmostEqual(report["downside_threshold"], -0.1)
            # Holding loses 10% each day. Daily 80/20 mixes lose 8% with cash and
            # 6% with the candidate's +10%. Both periods start from the last selection close.
            for key, daily_factor in (("holding_only", Fraction(9, 10)), ("with_cash", Fraction(92, 100)),
                                      ("with_candidates", Fraction(94, 100))):
                metrics = validation[key] if key != "with_candidates" else validation[key]["SPY"]
                expected = float(daily_factor ** 2 - 1)
                self.assertAlmostEqual(metrics["cumulative_return"], expected)
                self.assertAlmostEqual(metrics["maximum_drawdown"], -expected)
            excess = validation["with_candidates"]["SPY"]["downside_excess_over_cash_pp"]
            self.assertAlmostEqual(excess, 2.0)
            provider.change_future = True
            changed = json.loads(self.cli(port, *DOWNSIDE))
            self.assertEqual(changed["selection"], report["selection"])
            self.assertEqual(changed["downside_threshold"], report["downside_threshold"])
            self.assertNotEqual(changed["input"]["sha256"], report["input"]["sha256"])
            self.assertAlmostEqual(changed["validation"]["with_candidates"]["SPY"]["downside_excess_over_cash_pp"],
                                   -2.0)
        self.observe(exit=0, status=report["status"], downside_days=2, candidate_excess_pp=excess,
                     changed_candidate_excess_pp=-2.0)

    def test_holding_period_uses_the_selected_reference_through_validation(self):
        provider = Provider("holding_period")
        args = ("downside", "--holding-period-study", "--end", "2026-11-24")
        with provider.serve() as port:
            legacy = json.loads(self.cli(port, *args))
            self.assertEqual(legacy, json.loads(self.cli(port, *args, "--holding", "NVDA")))
            self.assertEqual(legacy["holding"], "NVDA")
            self.assertEqual(len(legacy["input_candidates"]), 35)
            self.assertEqual(legacy["windows"]["2026"]["status"], "no_suitable_candidate")

            provider.calls.clear()
            report = json.loads(self.cli(port, *args, "--holding", "SPY"))
            self.assertEqual(report["holding"], "SPY")
            self.assertEqual(set(report["input_candidates"]), set(legacy["input_candidates"]) - {"SPY"})
            bars_calls = [q for path, q, _ in provider.calls if path.endswith("/bars")]
            self.assertEqual(len(bars_calls), 4)
            for query in bars_calls:
                self.assertEqual(set(query["symbols"].split(",")), set(legacy["input_candidates"]))
            self.assertEqual(set(report["windows"]), {"2025", "2026"})
            window = report["windows"]["2026"]
            self.assertEqual(window["status"], "evaluated")
            self.assertEqual((window["selected"]["symbol"], window["selected"]["weight_percent"]), ("AGG", 20))
            for allocation, expected in (("holding_only", -0.19), ("with_cash", -0.1536), ("with_etf", -0.1164)):
                self.assertAlmostEqual(window["allocations"][allocation]["cumulative_return"], expected)
                self.assertAlmostEqual(window["allocations"][allocation]["maximum_drawdown"], -expected)
            self.assertTrue(window["validation_target_met"])

            provider.change_future = True
            changed = json.loads(self.cli(port, *args, "--holding", "SPY"))["windows"]["2026"]
            self.assertEqual(changed["selected"], window["selected"])
            self.assertEqual(changed["downside_threshold"], window["downside_threshold"])
            self.assertFalse(changed["validation_target_met"])

            provider.calls.clear()
            failure = json.loads(self.cli(port, *args, "--holding", "spy", code=1))
            self.assertEqual(failure["status"], "insufficient_data")
            self.assertEqual(failure["reason"], "Use uppercase US ticker symbols.")
            self.cli(port, *DOWNSIDE, "--holding", "SPY", code=2, reason="--holding requires --holding-period-study")
            self.assertEqual(provider.calls, [])
        self.observe(holding=report["holding"], candidate_count=len(report["input_candidates"]),
                     selected=window["selected"]["symbol"], validation_target_met=window["validation_target_met"],
                     changed_validation_target_met=changed["validation_target_met"])
