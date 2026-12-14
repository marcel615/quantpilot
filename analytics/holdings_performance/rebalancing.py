"""Compare dollar-based reallocations of actual holdings at the latest completed closes."""

from collections.abc import Callable
from datetime import date
from decimal import ROUND_CEILING, Decimal, localcontext
from typing import Any, TypeGuard

from conditions.portfolio import ConditionError, InvalidConditions, is_symbol
from portfolio_risk.service import InsufficientData

from .request import MAX_HOLDINGS, PortfolioInput, _portfolio
from .service import latest_closes
from .valuation import CENT, HUNDRED, money, value_portfolios

ZERO = Decimal(0)
MAX_AMOUNT = Decimal("1000000000000")


def rebalance(
    payload: object, get: Callable[[str, dict[str, Any]], str], today: date
) -> dict[str, Any]:
    request = payload if isinstance(payload, dict) else {}
    errors: list[ConditionError] = []
    portfolio = _portfolio(request.get("portfolio"), "portfolio", errors)
    target = _targets(request.get("targets"), errors)
    contribution = _amount(request, "contribution", errors)
    withdrawal = _amount(request, "withdrawal", errors)
    if errors or portfolio is None:
        raise InvalidConditions(errors)

    symbols = sorted({holding.symbol for holding in portfolio.holdings} | target.keys())
    as_of, quotes = latest_closes(symbols, get, today)
    missing = [
        symbol
        for symbol in symbols
        if symbol not in quotes or quotes[symbol].close <= 0
    ]
    if missing:
        raise InsufficientData(
            [
                ConditionError(
                    "prices", f"종가를 확인할 수 없는 종목: {', '.join(missing)}"
                )
            ]
        )
    stale = [symbol for symbol in symbols if quotes[symbol].day < as_of]
    with localcontext() as context:
        context.prec = 60
        valuation = value_portfolios([portfolio], {}, quotes, as_of)["portfolios"][0]
        return {
            "asOf": as_of.isoformat(),
            "currency": "USD",
            "staleSymbols": stale,
            "scenarios": _scenarios(
                portfolio, valuation, target, symbols, contribution, withdrawal
            ),
        }


def _targets(raw: object, errors: list[ConditionError]) -> dict[str, Decimal]:
    targets: dict[str, Decimal] = {}
    if isinstance(raw, dict) and 1 <= len(raw) <= MAX_HOLDINGS:
        for symbol, value in raw.items():
            if not is_symbol(symbol) or not _money_input(value, HUNDRED) or value <= 0:
                break
            targets[symbol] = Decimal(value) / HUNDRED
        if len(targets) == len(raw) and sum(targets.values(), ZERO) == 1:
            return targets
    errors.append(
        ConditionError("targets", "목표 비중은 종목별 양수이고 합계는 100%여야 합니다.")
    )
    return {}


def _money_input(value: object, maximum: Decimal) -> TypeGuard[int | Decimal]:
    if isinstance(value, bool) or not isinstance(value, (int, Decimal)):
        return False
    decimal = Decimal(value)
    return (
        decimal.is_finite() and ZERO <= decimal <= maximum and decimal == money(decimal)
    )


def _amount(request: dict[str, Any], key: str, errors: list[ConditionError]) -> Decimal:
    value = request.get(key)
    if _money_input(value, MAX_AMOUNT):
        return Decimal(value)
    errors.append(ConditionError(key, "0~1조 달러 사이에서 센트 단위로 입력해 주세요."))
    return ZERO


def _scenarios(
    portfolio: PortfolioInput,
    valuation: dict[str, Any],
    target: dict[str, Decimal],
    symbols: list[str],
    contribution: Decimal,
    withdrawal: Decimal,
) -> list[dict[str, Any]]:
    valued = {row["symbol"]: row for row in valuation["holdings"]}
    prices = {symbol: row["price"] for symbol, row in valued.items()}
    basis = {holding.symbol: holding.average_price for holding in portfolio.holdings}
    current = {
        symbol: valued.get(symbol, {}).get("marketValue", ZERO) for symbol in symbols
    }
    total = valuation["totals"]["marketValue"]

    def target_at(value: Decimal) -> dict[str, Decimal]:
        return {symbol: target.get(symbol, ZERO) * value for symbol in symbols}

    mixed = target_at(total + contribution)
    deficits = {
        symbol: max(ZERO, mixed[symbol] - current[symbol]) for symbol in symbols
    }
    total_deficits = sum(deficits.values(), ZERO)
    # Allocate only among deficits. With insufficient funds this minimizes the remaining absolute
    # weight deviation, splitting ties proportionally to the deficits without selling anything.
    buy_only = (
        mixed
        if total_deficits == contribution
        else {
            symbol: current[symbol] + contribution * deficits[symbol] / total_deficits
            for symbol in symbols
        }
    )
    excluded_holding = any(
        current[symbol] > 0 for symbol in symbols if symbol not in target
    )
    # Round the required total upwards, then subtract cash already included in this scenario.
    needed = max(
        (current[symbol] / fraction for symbol, fraction in target.items()),
    )
    additional = max(
        ZERO,
        max(CENT, needed.quantize(CENT, rounding=ROUND_CEILING)) - total - contribution,
    )
    cash_raised = min(withdrawal, total)
    return [
        _report(
            "TRADE",
            target_at(total),
            current,
            valued,
            target,
            prices,
            basis,
            total,
            total > 0,
        ),
        _report(
            "BUY_ONLY",
            buy_only,
            current,
            valued,
            target,
            prices,
            basis,
            total + contribution,
            not excluded_holding and additional == 0 and total + contribution > 0,
            additional=None if excluded_holding else additional,
        ),
        _report(
            "MIXED",
            mixed,
            current,
            valued,
            target,
            prices,
            basis,
            total + contribution,
            total + contribution > 0,
        ),
        _report(
            "WITHDRAW",
            target_at(total - cash_raised),
            current,
            valued,
            target,
            prices,
            basis,
            total - cash_raised,
            total > withdrawal,
            cash_raised=cash_raised,
            cash_shortfall=withdrawal - cash_raised,
        ),
    ]


def _report(
    mode: str,
    end: dict[str, Decimal],
    current: dict[str, Decimal],
    valued: dict[str, dict[str, Any]],
    target: dict[str, Decimal],
    prices: dict[str, Decimal],
    basis: dict[str, Decimal],
    ending_total: Decimal,
    target_reached: bool,
    *,
    additional: Decimal | None = None,
    cash_raised: Decimal = ZERO,
    cash_shortfall: Decimal = ZERO,
) -> dict[str, Any]:
    rows = []
    for symbol, value in end.items():
        trade = value - current[symbol]
        pnl = ZERO
        if trade < 0:
            pnl = (-trade / prices[symbol]) * (prices[symbol] - basis[symbol])
        rows.append(
            {
                "symbol": symbol,
                "targetWeightPercent": HUNDRED * target.get(symbol, ZERO),
                "currentWeightPercent": valued.get(symbol, {}).get(
                    "weightPercent", ZERO
                ),
                "afterWeightPercent": money(value * HUNDRED / ending_total)
                if ending_total
                else None,
                "buyAmount": money(max(ZERO, trade)),
                "sellAmount": money(max(ZERO, -trade)),
                "realizedPnl": money(pnl),
            }
        )
    return {
        "mode": mode,
        "targetReached": target_reached,
        "additionalContribution": additional,
        "cashRaised": cash_raised,
        "cashShortfall": cash_shortfall,
        "rows": rows,
    }
