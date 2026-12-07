from datetime import date
from decimal import Decimal

from downside.experiment import price_metrics


def synthetic_price_metrics() -> dict[str, float]:
    prices = {
        date(2026, 1, 5): Decimal("100"),
        date(2026, 1, 6): Decimal("120"),
        date(2026, 1, 7): Decimal("90"),
        date(2026, 1, 8): Decimal("110"),
    }
    metrics = price_metrics(prices, sorted(prices))
    return {
        "cumulativeReturn": metrics["cumulative_return"],
        "maximumDrawdown": metrics["maximum_drawdown"],
    }
