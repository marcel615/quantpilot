"""Value holdings at the latest closes: cost, market value, unrealized result, weights and concentration."""

from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from datetime import date
from decimal import ROUND_HALF_UP, Decimal
from typing import Any

from .request import PortfolioInput

CENT = Decimal("0.01")
HUNDRED = Decimal(100)
BASIS_POINTS = Decimal(10000)
UNCLASSIFIED = "미분류"
MAX_ANALYSIS_SYMBOLS = 40


@dataclass(frozen=True)
class Quote:
    day: date
    close: Decimal


@dataclass(frozen=True)
class _Position:
    symbol: str
    quantity: Decimal
    cost: Decimal
    exact_cost: Decimal
    price: Decimal | None
    price_date: date | None
    value: Decimal | None


def money(value: Decimal) -> Decimal:
    return value.quantize(CENT, rounding=ROUND_HALF_UP)


def value_portfolios(
    portfolios: Sequence[PortfolioInput],
    sectors: Mapping[str, str],
    quotes: Mapping[str, Quote],
    as_of: date,
) -> dict[str, Any]:
    """Each portfolio and their consolidation, by symbol, so one asset is never counted twice.

    Values are rounded to cents per holding first, so a total is exactly the sum of the amounts shown.
    """
    per_portfolio: list[list[_Position]] = []
    for portfolio in portfolios:
        positions = []
        for holding in portfolio.holdings:
            quote = quotes.get(holding.symbol)
            positions.append(
                _Position(
                    holding.symbol,
                    holding.quantity,
                    money(holding.quantity * holding.average_price),
                    holding.quantity * holding.average_price,
                    None if quote is None else quote.close,
                    None if quote is None else quote.day,
                    None if quote is None else money(holding.quantity * quote.close),
                )
            )
        per_portfolio.append(positions)
    merged = _merge([position for positions in per_portfolio for position in positions])
    consolidated = _summary(merged, sectors, as_of)
    consolidated["analysisAllocations"] = _analysis_allocations(consolidated)
    return {
        "asOf": as_of.isoformat(),
        "currency": "USD",
        "consolidated": consolidated,
        "portfolios": [
            {
                "id": portfolio.id,
                "name": portfolio.name,
                **_summary(positions, sectors, as_of),
            }
            for portfolio, positions in zip(portfolios, per_portfolio, strict=True)
        ],
    }


def percent_allocations(values: Sequence[Decimal]) -> list[Decimal]:
    """Percentages in hundredths that add up to exactly 100, each at least 0.01, in proportion to the values."""
    total = sum(values, Decimal(0))
    exact = [value / total * BASIS_POINTS for value in values]
    units = [max(1, int(share)) for share in exact]
    surplus = int(BASIS_POINTS) - sum(units)
    if surplus > 0:
        by_remainder = sorted(
            range(len(units)), key=lambda i: (-(exact[i] - int(exact[i])), i)
        )
        for index in by_remainder[:surplus]:
            units[index] += 1
    while surplus < 0:
        largest = max(range(len(units)), key=lambda i: (units[i], -i))
        units[largest] -= 1
        surplus += 1
    return [Decimal(unit) / HUNDRED for unit in units]


def _merge(positions: Sequence[_Position]) -> list[_Position]:
    by_symbol: dict[str, _Position] = {}
    for position in positions:
        held = by_symbol.get(position.symbol)
        if held is None:
            by_symbol[position.symbol] = position
        else:
            by_symbol[position.symbol] = _Position(
                position.symbol,
                held.quantity + position.quantity,
                held.cost + position.cost,
                held.exact_cost + position.exact_cost,
                position.price,
                position.price_date,
                None
                if position.value is None or held.value is None
                else held.value + position.value,
            )
    return list(by_symbol.values())


def _summary(
    positions: Sequence[_Position], sectors: Mapping[str, str], as_of: date
) -> dict[str, Any]:
    priced = [position for position in positions if position.value is not None]
    total_value = sum((position.value or Decimal(0) for position in priced), Decimal(0))
    priced_cost = sum((position.cost for position in priced), Decimal(0))
    pnl = total_value - priced_cost
    ordered = sorted(
        positions, key=lambda p: (p.value is None, -(p.value or Decimal(0)), p.symbol)
    )
    sector_values: dict[str, Decimal] = {}
    for position in priced:
        sector = sectors.get(position.symbol) or UNCLASSIFIED
        sector_values[sector] = sector_values.get(sector, Decimal(0)) + (
            position.value or Decimal(0)
        )
    sector_rows = sorted(sector_values.items(), key=lambda item: (-item[1], item[0]))
    return {
        "totals": {
            "cost": sum((position.cost for position in positions), Decimal(0)),
            "pricedCost": priced_cost,
            "marketValue": total_value,
            "unrealizedPnl": pnl,
            "returnPercent": _percent(pnl, priced_cost),
        },
        "holdings": [
            _holding_row(position, sectors, total_value, as_of) for position in ordered
        ],
        "sectors": [
            {
                "sector": name,
                "marketValue": value,
                "weightPercent": _percent(value, total_value),
            }
            for name, value in sector_rows
        ],
        "concentration": {
            "topSymbol": _top(
                [(p.symbol, p.value or Decimal(0)) for p in priced], total_value
            ),
            "symbolHerfindahl": _herfindahl(
                [p.value or Decimal(0) for p in priced], total_value
            ),
            "topSector": _top(sector_rows, total_value, "sector"),
            "sectorHerfindahl": _herfindahl(
                [value for _, value in sector_rows], total_value
            ),
        },
        "unpriced": sorted(
            position.symbol for position in positions if position.value is None
        ),
    }


def _holding_row(
    position: _Position, sectors: Mapping[str, str], total_value: Decimal, as_of: date
) -> dict[str, Any]:
    pnl = None if position.value is None else position.value - position.cost
    return {
        "symbol": position.symbol,
        "sector": sectors.get(position.symbol) or UNCLASSIFIED,
        "quantity": position.quantity,
        # From the unrounded cost, so a tiny holding keeps the price it was entered with.
        "averagePrice": (position.exact_cost / position.quantity).quantize(
            Decimal("0.0001"), rounding=ROUND_HALF_UP
        ),
        "cost": position.cost,
        "price": position.price,
        "priceDate": None
        if position.price_date is None
        else position.price_date.isoformat(),
        "stalePrice": position.price_date is not None and position.price_date < as_of,
        "marketValue": position.value,
        "unrealizedPnl": pnl,
        "returnPercent": None if pnl is None else _percent(pnl, position.cost),
        "weightPercent": None
        if position.value is None
        else _percent(position.value, total_value),
    }


def _percent(part: Decimal, whole: Decimal) -> Decimal | None:
    if whole == 0:
        return None
    return (part / whole * HUNDRED).quantize(CENT, rounding=ROUND_HALF_UP)


def _top(
    rows: Sequence[tuple[str, Decimal]], total: Decimal, key: str = "symbol"
) -> dict[str, Any] | None:
    if total == 0 or not rows:
        return None
    name, value = min(rows, key=lambda row: (-row[1], row[0]))
    return {key: name, "weightPercent": _percent(value, total)}


def _herfindahl(values: Sequence[Decimal], total: Decimal) -> Decimal | None:
    if total == 0:
        return None
    return sum(((value / total) ** 2 for value in values), Decimal(0)).quantize(
        Decimal("0.0001"), rounding=ROUND_HALF_UP
    )


def _analysis_allocations(
    consolidated: Mapping[str, Any],
) -> list[dict[str, Any]] | None:
    """Current weights for a comparison; only when every holding is priced and the analysis size limit holds."""
    holdings = consolidated["holdings"]
    if consolidated["unpriced"] or not 0 < len(holdings) <= MAX_ANALYSIS_SYMBOLS:
        return None
    if consolidated["totals"]["marketValue"] <= 0:
        return (
            None  # holdings worth less than a cent in total have no weights to compare
        )
    weights = percent_allocations([holding["marketValue"] for holding in holdings])
    return [
        {"symbol": holding["symbol"], "weightPercent": weight}
        for holding, weight in zip(holdings, weights, strict=True)
    ]
