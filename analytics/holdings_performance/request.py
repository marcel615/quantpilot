"""Validate the holdings of a valuation request."""

from collections.abc import Mapping
from dataclasses import dataclass
from decimal import Decimal
from typing import Any

from conditions.portfolio import ConditionError, InvalidConditions, is_symbol

MAX_PORTFOLIOS = 20
MAX_HOLDINGS = 40
# Every portfolio may hold its own 40 symbols, so the limit is what the saved portfolios can add up to.
MAX_SYMBOLS = MAX_PORTFOLIOS * MAX_HOLDINGS
MAX_NAME_LENGTH = 40
MAX_QUANTITY = Decimal("1000000000000")
MAX_PRICE = Decimal("1000000000")
QUANTITY_PLACES = 8
PRICE_PLACES = 4


@dataclass(frozen=True)
class HoldingInput:
    symbol: str
    quantity: Decimal
    average_price: Decimal


@dataclass(frozen=True)
class PortfolioInput:
    id: str
    name: str
    holdings: tuple[HoldingInput, ...]


@dataclass(frozen=True)
class ValuationRequest:
    portfolios: tuple[PortfolioInput, ...]
    sectors: Mapping[str, str]


def parse_request(payload: object) -> ValuationRequest:
    """The holdings to value; every violation is collected and raised together."""
    errors: list[ConditionError] = []
    request = payload if isinstance(payload, dict) else {}
    raw_portfolios = request.get("portfolios")
    portfolios: list[PortfolioInput] = []
    if (
        not isinstance(raw_portfolios, list)
        or not 1 <= len(raw_portfolios) <= MAX_PORTFOLIOS
    ):
        errors.append(
            ConditionError(
                "portfolios",
                f"포트폴리오는 1개 이상 {MAX_PORTFOLIOS}개 이하의 목록이어야 합니다.",
            )
        )
    else:
        for index, item in enumerate(raw_portfolios):
            portfolio = _portfolio(item, f"portfolios[{index}]", errors)
            if portfolio is not None:
                portfolios.append(portfolio)
    if (
        len({holding.symbol for p in portfolios for holding in p.holdings})
        > MAX_SYMBOLS
    ):
        errors.append(
            ConditionError(
                "portfolios", f"서로 다른 종목은 {MAX_SYMBOLS}개 이하여야 합니다."
            )
        )
    sectors = _sectors(request.get("sectors", {}), errors)
    if errors:
        raise InvalidConditions(errors)
    return ValuationRequest(tuple(portfolios), sectors)


def _portfolio(
    item: object, field: str, errors: list[ConditionError]
) -> PortfolioInput | None:
    if not isinstance(item, dict):
        errors.append(ConditionError(field, "포트폴리오는 객체여야 합니다."))
        return None
    before = len(errors)
    identifier = item.get("id")
    if not isinstance(identifier, str) or not 1 <= len(identifier) <= 64:
        errors.append(
            ConditionError(
                f"{field}.id", "포트폴리오 식별자는 1~64자의 문자열이어야 합니다."
            )
        )
    name = item.get("name")
    if not isinstance(name, str) or not 1 <= len(name) <= MAX_NAME_LENGTH:
        errors.append(
            ConditionError(
                f"{field}.name",
                f"포트폴리오 이름은 1~{MAX_NAME_LENGTH}자의 문자열이어야 합니다.",
            )
        )
    raw = item.get("holdings")
    holdings: list[HoldingInput] = []
    if not isinstance(raw, list) or not 1 <= len(raw) <= MAX_HOLDINGS:
        errors.append(
            ConditionError(
                f"{field}.holdings",
                f"보유 종목은 1개 이상 {MAX_HOLDINGS}개 이하의 목록이어야 합니다.",
            )
        )
    else:
        seen: set[str] = set()
        for index, entry in enumerate(raw):
            holding = _holding(entry, f"{field}.holdings[{index}]", seen, errors)
            if holding is not None:
                holdings.append(holding)
    if len(errors) > before:
        return None
    return PortfolioInput(str(identifier), str(name), tuple(holdings))


def _holding(
    entry: object, field: str, seen: set[str], errors: list[ConditionError]
) -> HoldingInput | None:
    if not isinstance(entry, dict):
        errors.append(ConditionError(field, "보유 종목은 객체여야 합니다."))
        return None
    before = len(errors)
    symbol = entry.get("symbol")
    if not isinstance(symbol, str) or not is_symbol(symbol):
        errors.append(
            ConditionError(f"{field}.symbol", "종목은 올바른 티커 형식이어야 합니다.")
        )
    elif symbol in seen:
        errors.append(
            ConditionError(
                f"{field}.symbol", "같은 종목을 한 포트폴리오에 두 번 넣을 수 없습니다."
            )
        )
    else:
        seen.add(symbol)
    quantity = _positive(entry.get("quantity"), MAX_QUANTITY, QUANTITY_PLACES)
    if quantity is None:
        errors.append(
            ConditionError(
                f"{field}.quantity",
                f"수량은 0 초과 {MAX_QUANTITY:,} 이하이고 소수 {QUANTITY_PLACES}자리까지의 숫자여야 합니다.",
            )
        )
    price = _positive(entry.get("averagePrice"), MAX_PRICE, PRICE_PLACES)
    if price is None:
        errors.append(
            ConditionError(
                f"{field}.averagePrice",
                f"평균 매입 가격은 0 초과 {MAX_PRICE:,} 이하이고 소수 {PRICE_PLACES}자리까지의 숫자여야 합니다.",
            )
        )
    if len(errors) > before or quantity is None or price is None:
        return None
    return HoldingInput(str(symbol), quantity, price)


def _positive(value: Any, maximum: Decimal, places: int) -> Decimal | None:
    # Strings and booleans are rejected; the JSON reader gives exact decimals for non-integers.
    if isinstance(value, bool) or not isinstance(value, (int, Decimal)):
        return None
    number = Decimal(value)
    if not number.is_finite() or not 0 < number <= maximum:
        return None
    if number != number.quantize(Decimal(1).scaleb(-places)):
        return None
    return number


def _sectors(value: object, errors: list[ConditionError]) -> dict[str, str]:
    if isinstance(value, dict) and all(
        isinstance(symbol, str) and isinstance(sector, str)
        for symbol, sector in value.items()
    ):
        return dict(value)
    errors.append(
        ConditionError("sectors", "종목별 업종은 티커와 업종 이름의 쌍이어야 합니다.")
    )
    return {}
