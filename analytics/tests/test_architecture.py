"""Enforce the existing dependency direction without importing application code."""

import ast
from importlib.util import resolve_name
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
DEPENDENCIES = {
    "analysis_service": {
        "analysis_service",
        "conditions",
        "downside",
        "holdings_performance",
        "portfolio_backtest",
        "portfolio_followup",
        "portfolio_recommendations",
        "portfolio_comparison",
        "portfolio_risk",
    },
    "portfolio_recommendations": {
        "portfolio_recommendations", "downside", "market_data", "conditions", "portfolio_risk", "portfolio_comparison",
    },
    "conditions": {"conditions"},
    "market_data": {"market_data"},
    "forecast": {"forecast", "market_data"},
    "downside": {"downside", "market_data"},
    "holdings_performance": {"holdings_performance", "market_data", "conditions", "portfolio_risk"},
    "portfolio_risk": {"portfolio_risk", "market_data", "conditions"},
    "portfolio_backtest": {"portfolio_backtest", "portfolio_risk", "conditions"},
    "portfolio_followup": {
        "portfolio_followup",
        "portfolio_comparison",
        "portfolio_risk",
        "market_data",
        "conditions",
    },
    "portfolio_comparison": {
        "portfolio_comparison",
        "portfolio_risk",
        "market_data",
        "conditions",
    },
}


def import_targets(node, package):
    if isinstance(node, ast.Import):
        return [alias.name for alias in node.names]
    if isinstance(node, ast.ImportFrom):
        module = node.module or ""
        if node.level:
            module = resolve_name("." * node.level + module, package)
        return [f"{module}.{alias.name}" for alias in node.names]
    return []


def boundary_violations(source, relative_path):
    package = ".".join(relative_path.parts[:-1])
    owner = relative_path.parts[0]
    allowed = DEPENDENCIES.get(owner, {"analysis_service"})
    for node in ast.walk(ast.parse(source, filename=relative_path.as_posix())):
        for target in import_targets(node, package):
            imported = target.split(".")
            if imported[0] == "analysis_demo":
                yield f"{relative_path.as_posix()}:{node.lineno}: {target}"
                continue
            if imported[0] not in DEPENDENCIES:
                continue
            if imported[0] not in allowed or "__main__" in imported[1:]:
                yield f"{relative_path.as_posix()}:{node.lineno}: {target}"


class ArchitectureTests(unittest.TestCase):
    def test_packages_follow_the_dependency_direction(self):
        entrypoint = ROOT / "analysis_demo.py"
        self.assertEqual(list(boundary_violations(entrypoint.read_text(encoding="utf-8"), Path(entrypoint.name))), [])
        for owner in DEPENDENCIES:
            with self.subTest(package=owner):
                files = sorted((ROOT / owner).rglob("*.py"))
                self.assertTrue(files, f"No modules found in {owner}")
                violations = [
                    violation
                    for file in files
                    for violation in boundary_violations(
                        file.read_text(encoding="utf-8"), file.relative_to(ROOT)
                    )
                ]
                self.assertEqual(violations, [], "\n".join(violations))

    def test_detects_reverse_sibling_and_cli_imports(self):
        cases = (
            ("market_data/pipeline.py", "import forecast.experiment as model"),
            ("conditions/portfolio.py", "from market_data import pipeline"),
            ("downside/experiment.py", "from conditions import portfolio"),
            ("forecast/experiment.py", "from downside import experiment"),
            ("downside/holding_period.py", "from . import __main__"),
            ("forecast/experiment.py", "from market_data.__main__ import check_sample"),
            ("forecast/__main__.py", "from market_data.__main__ import main"),
            ("conditions/portfolio.py", "from analysis_service import http"),
            ("conditions/portfolio.py", "import analysis_demo"),
            ("analysis_service/http.py", "from forecast import experiment"),
            ("analysis_demo.py", "from conditions import portfolio"),
        )
        for path, source in cases:
            with self.subTest(path=path, source=source):
                violations = list(boundary_violations(source, Path(path)))
                self.assertEqual(len(violations), 1)
                self.assertTrue(violations[0].startswith(f"{path}:1:"))

    def test_accepts_local_shared_and_http_boundary_imports(self):
        cases = (
            ("market_data/pipeline.py", "from .alpaca import DataError"),
            ("forecast/experiment.py", "from market_data.pipeline import price_return"),
            ("forecast/__main__.py", "from market_data.sample import check_sample"),
            ("analysis_demo.py", "from analysis_service.http import AnalysisDemoHandler"),
            ("analysis_service/http.py", "from conditions.portfolio import resolve_conditions"),
        )
        for path, source in cases:
            with self.subTest(path=path, source=source):
                self.assertEqual(list(boundary_violations(source, Path(path))), [])
