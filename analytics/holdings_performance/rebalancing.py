"""Compare dollar-based reallocations of actual holdings at the latest completed closes."""

from collections.abc import Callable
from dataclasses import dataclass
from datetime import date
from decimal import ROUND_CEILING, Decimal, localcontext
from typing import Any, TypeGuard

from conditions.portfolio import ConditionError, InvalidConditions, is_symbol
from portfolio_risk.service import InsufficientData

from .request import MAX_HOLDINGS, _portfolio
from .service import latest_closes
from .valuation import CENT, HUNDRED, money, percent

ZERO = Decimal(0)
MAX_AMOUNT = Decimal("1000000000000")


@dataclass(frozen=True)
class _Position:
    value: Decimal
    close: Decimal
    average_price: Decimal
    target: Decimal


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
        holdings = {holding.symbol: holding for holding in portfolio.holdings}
        positions = {}
        for symbol in symbols:
            holding = holdings.get(symbol)
            close = quotes[symbol].close
            positions[symbol] = _Position(
                holding.quantity * close if holding else ZERO,
                close,
                holding.average_price if holding else ZERO,
                target.get(symbol, ZERO),
            )
        return {
            "asOf": as_of.isoformat(),
            "currency": "USD",
            "staleSymbols": stale,
            "scenarios": _scenarios(positions, contribution, withdrawal),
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
    positions: dict[str, _Position],
    contribution: Decimal,
    withdrawal: Decimal,
) -> list[dict[str, Any]]:
    total = sum((position.value for position in positions.values()), ZERO)

    def target_at(value: Decimal) -> dict[str, Decimal]:
        return {
            symbol: position.target * value for symbol, position in positions.items()
        }

    mixed = target_at(total + contribution)
    deficits = {
        symbol: max(ZERO, mixed[symbol] - position.value)
        for symbol, position in positions.items()
    }
    total_deficits = sum(deficits.values(), ZERO)
    # Allocate only among deficits. With insufficient funds this minimizes the remaining absolute
    # weight deviation, splitting ties proportionally to the deficits without selling anything.
    buy_only = (
        mixed
        if total_deficits == contribution
        else {
            symbol: position.value + contribution * deficits[symbol] / total_deficits
            for symbol, position in positions.items()
        }
    )
    excluded_holding = any(
        position.value > 0 and position.target == 0 for position in positions.values()
    )
    needed = max(
        position.value / position.target
        for position in positions.values()
        if position.target > 0
    )
    additional = max(
        ZERO,
        (needed - total - contribution).quantize(CENT, rounding=ROUND_CEILING),
    )
    cash_raised = min(withdrawal, total)
    return [
        _report(
            "TRADE",
            target_at(total),
            positions,
            total,
            total,
            True,
        ),
        _report(
            "BUY_ONLY",
            buy_only,
            positions,
            total,
            total + contribution,
            not excluded_holding and additional == 0,
            additional=None if excluded_holding else additional,
        ),
        _report(
            "MIXED",
            mixed,
            positions,
            total,
            total + contribution,
            True,
        ),
        _report(
            "WITHDRAW",
            target_at(total - cash_raised),
            positions,
            total,
            total - cash_raised,
            total > withdrawal,
            cash_raised=cash_raised,
            cash_shortfall=withdrawal - cash_raised,
        ),
    ]


def _report(
    mode: str,
    end: dict[str, Decimal],
    positions: dict[str, _Position],
    total: Decimal,
    ending_total: Decimal,
    target_reached: bool,
    *,
    additional: Decimal | None = None,
    cash_raised: Decimal = ZERO,
    cash_shortfall: Decimal = ZERO,
) -> dict[str, Any]:
    rows = []
    for symbol, value in end.items():
        position = positions[symbol]
        trade = value - position.value
        pnl = ZERO
        if trade < 0:
            pnl = (-trade / position.close) * (position.close - position.average_price)
        rows.append(
            {
                "symbol": symbol,
                "targetWeightPercent": HUNDRED * position.target,
                "currentWeightPercent": percent(position.value, total),
                "afterWeightPercent": percent(value, ending_total),
                "buyAmount": money(max(ZERO, trade)),
                "sellAmount": money(max(ZERO, -trade)),
                "realizedPnl": money(pnl),
            }
        )
    return {
        "mode": mode,
        "targetReached": target_reached,
        "additionalContribution": additional,
        "cashRaised": money(cash_raised),
        "cashShortfall": money(cash_shortfall),
        "rows": rows,
    }
