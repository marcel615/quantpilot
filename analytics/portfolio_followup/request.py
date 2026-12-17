"""Validate the two compositions of a change and the moments that bound the comparison."""

from dataclasses import dataclass
from datetime import UTC, datetime
from decimal import Decimal, InvalidOperation

from conditions.portfolio import (
    ConditionError,
    InvalidConditions,
    is_symbol,
    parse_percent,
)

MAX_POSITIONS = 40
# The two compositions may hold entirely different symbols.
MAX_SYMBOLS = 2 * MAX_POSITIONS
MAX_QUANTITY = Decimal("1000000000000")
QUANTITY_PLACES = Decimal("0.00000001")
BASES = ("WEIGHT", "QUANTITY")


@dataclass(frozen=True)
class Position:
    """A target weight in percent (basis WEIGHT) or a number of held units (basis QUANTITY)."""

    symbol: str
    amount: Decimal


@dataclass(frozen=True)
class Request:
    basis: str
    before: tuple[Position, ...]
    after: tuple[Position, ...]
    changed_at: datetime
    until: datetime | None

    @property
    def symbols(self) -> list[str]:
        return sorted({item.symbol for item in (*self.before, *self.after)})


def parse_request(payload: object, now: datetime) -> Request:
    """The comparison to run; every violation is collected and raised together."""
    errors: list[ConditionError] = []
    fields = payload if isinstance(payload, dict) else {}
    basis = fields.get("basis")
    if basis not in BASES:
        errors.append(
            ConditionError("basis", "구성 기준은 WEIGHT 또는 QUANTITY여야 합니다.")
        )
    key = "quantity" if basis == "QUANTITY" else "weightPercent"
    before = _positions(fields.get("before"), "before", str(basis), key, errors)
    after = _positions(fields.get("after"), "after", str(basis), key, errors)
    changed_at = _instant(fields.get("changedAt"), "changedAt", errors)
    until = None
    if fields.get("until") is not None:
        until = _instant(fields.get("until"), "until", errors)
    if changed_at is not None:
        if changed_at > now:
            errors.append(
                ConditionError("changedAt", "변경 시각은 현재 이후일 수 없습니다.")
            )
        if until is not None and until <= changed_at:
            errors.append(
                ConditionError("until", "다음 변경 시각은 변경 시각보다 뒤여야 합니다.")
            )
    if before and after and _by_symbol(before) == _by_symbol(after):
        errors.append(ConditionError("after", "변경 전후 구성이 같습니다."))
    request = Request(str(basis), tuple(before), tuple(after), changed_at or now, until)
    if not errors and len(request.symbols) > MAX_SYMBOLS:
        errors.append(
            ConditionError("after", f"비교 종목은 {MAX_SYMBOLS}개 이하여야 합니다.")
        )
    if errors:
        raise InvalidConditions(errors)
    return request


def _by_symbol(positions: list[Position]) -> dict[str, Decimal]:
    return {item.symbol: item.amount for item in positions}


def _positions(
    value: object, field: str, basis: str, key: str, errors: list[ConditionError]
) -> list[Position]:
    if not isinstance(value, list) or not 1 <= len(value) <= MAX_POSITIONS:
        errors.append(
            ConditionError(field, f"종목은 1개 이상 {MAX_POSITIONS}개 이하여야 합니다.")
        )
        return []
    problems = len(errors)
    result: list[Position] = []
    seen: set[str] = set()
    for index, item in enumerate(value):
        row = item if isinstance(item, dict) else {}
        where = f"{field}[{index}]"
        symbol = row.get("symbol")
        if not is_symbol(symbol):
            errors.append(
                ConditionError(f"{where}.symbol", "올바른 티커를 입력하세요.")
            )
            continue
        assert isinstance(symbol, str)
        if symbol in seen:
            errors.append(
                ConditionError(
                    f"{where}.symbol", "같은 티커를 두 번 입력할 수 없습니다."
                )
            )
            continue
        seen.add(symbol)
        amount = (
            _quantity(row.get(key), f"{where}.{key}", errors)
            if basis == "QUANTITY"
            else parse_percent(row.get(key), f"{where}.{key}", errors)
        )
        if amount is not None:
            result.append(Position(symbol, amount))
    if len(errors) != problems:
        return []
    if basis == "WEIGHT" and sum((p.amount for p in result), Decimal(0)) != 100:
        errors.append(
            ConditionError(field, "종목 비중의 합계는 정확히 100%여야 합니다.")
        )
        return []
    return result


def _quantity(
    value: object, field: str, errors: list[ConditionError]
) -> Decimal | None:
    if isinstance(value, (int, Decimal)) and not isinstance(value, bool):
        try:
            amount = Decimal(value)
            if (
                amount.is_finite()
                and 0 < amount <= MAX_QUANTITY
                and amount == amount.quantize(QUANTITY_PLACES)
            ):
                return amount
        except InvalidOperation:
            pass
    errors.append(
        ConditionError(
            field, "수량은 0 초과 1조 이하이고 소수 여덟째 자리까지의 숫자여야 합니다."
        )
    )
    return None


def _instant(
    value: object, field: str, errors: list[ConditionError]
) -> datetime | None:
    if isinstance(value, str):
        try:
            parsed = datetime.fromisoformat(value)
        except ValueError:
            parsed = None
        if parsed is not None and parsed.utcoffset() is not None:
            return parsed.astimezone(UTC)
    errors.append(
        ConditionError(field, "시각은 UTC 오프셋을 포함한 ISO-8601 형식이어야 합니다.")
    )
    return None
