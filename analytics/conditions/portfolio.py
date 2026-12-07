"""Validate portfolio analysis conditions and fix the weights they imply."""

from collections.abc import Sequence
from dataclasses import dataclass
from datetime import date
from decimal import Decimal, InvalidOperation
import re
from typing import Literal, NotRequired, TypedDict

MAX_SYMBOLS = 40
MINIMUM_PERIOD_DAYS = 90
RISK_TARGETS = ("MAX_DRAWDOWN", "CRASH_DAY_LOSS", "VOLATILITY")
WEIGHT_MODES = ("AUTO", "MANUAL")

_SYMBOL = re.compile(r"[A-Z0-9]{1,12}(?:[.-][A-Z0-9]{1,4})?")
_DATE = re.compile(r"\d{4}-\d{2}-\d{2}")
_HUNDRED = Decimal(100)
_CENT = Decimal("0.01")


class ConfirmedPeriod(TypedDict):
    startDate: str
    endDate: str


class Allocation(TypedDict):
    symbol: str
    weightPercent: Decimal


class ConfirmedWeights(TypedDict):
    mode: Literal["AUTO", "MANUAL"]
    minimumWeightPercent: NotRequired[Decimal]
    allocations: list[Allocation]


class ConfirmedConditions(TypedDict):
    symbols: list[str]
    period: ConfirmedPeriod
    riskTarget: str
    weights: ConfirmedWeights


@dataclass(frozen=True)
class ConditionError:
    field: str
    message: str


class InvalidConditions(ValueError):
    def __init__(self, errors: list[ConditionError]) -> None:
        super().__init__(
            "; ".join(f"{error.field}: {error.message}" for error in errors)
        )
        self.errors = tuple(errors)


def resolve_conditions(payload: object, today: date) -> ConfirmedConditions:
    """Return the confirmed conditions, or raise InvalidConditions with every problem found."""
    errors: list[ConditionError] = []
    data: dict[str, object] = payload if isinstance(payload, dict) else {}
    symbols = _symbols(data.get("symbols"), errors)
    period = _period(data.get("period"), today, errors)
    risk_target = data.get("riskTarget")
    if not isinstance(risk_target, str) or risk_target not in RISK_TARGETS:
        errors.append(ConditionError("riskTarget", "줄이고 싶은 위험을 선택하세요."))
    weights = _weights(data.get("weights"), symbols, errors)
    if errors:
        raise InvalidConditions(errors)
    assert period is not None and weights is not None and isinstance(risk_target, str)
    return {
        "symbols": symbols,
        "period": period,
        "riskTarget": risk_target,
        "weights": weights,
    }


def equal_weights(count: int) -> list[Decimal]:
    """Split 100% in cents, giving the leftover cents to the earliest symbols."""
    base, extra = divmod(int(_HUNDRED / _CENT), count)
    return [
        (Decimal(base + (1 if index < extra else 0)) * _CENT) for index in range(count)
    ]


def parse_percent(
    value: object, field: str, errors: list[ConditionError], allow_zero: bool = False
) -> Decimal | None:
    """A weight in percent (at most two decimals), or None after recording why it is not one."""
    return _percent(value, field, errors, allow_zero)


def is_symbol(value: object) -> bool:
    return isinstance(value, str) and _SYMBOL.fullmatch(value) is not None


def _symbols(value: object, errors: list[ConditionError]) -> list[str]:
    if not isinstance(value, list) or not value:
        errors.append(
            ConditionError("symbols", "분석 대상 종목을 하나 이상 선택하세요.")
        )
        return []
    if len(value) > MAX_SYMBOLS:
        errors.append(
            ConditionError(
                "symbols", f"분석 대상은 최대 {MAX_SYMBOLS}개까지 선택할 수 있습니다."
            )
        )
        return []
    if not all(isinstance(item, str) and _SYMBOL.fullmatch(item) for item in value):
        errors.append(ConditionError("symbols", "종목 티커 형식이 올바르지 않습니다."))
        return []
    if len(set(value)) != len(value):
        errors.append(
            ConditionError("symbols", "같은 종목을 중복해서 선택할 수 없습니다.")
        )
        return []
    return list(value)


def _period(
    value: object, today: date, errors: list[ConditionError]
) -> ConfirmedPeriod | None:
    if not isinstance(value, dict):
        errors.append(ConditionError("period", "분석 기간을 입력하세요."))
        return None
    start = _parse_date(value.get("startDate"), "period.startDate", errors)
    end = _parse_date(value.get("endDate"), "period.endDate", errors)
    if start is None or end is None:
        return None
    if end > today:
        errors.append(
            ConditionError("period.endDate", "종료일은 오늘 이후일 수 없습니다.")
        )
    elif end <= start:
        errors.append(
            ConditionError("period.endDate", "종료일은 시작일 이후여야 합니다.")
        )
    elif (end - start).days + 1 < MINIMUM_PERIOD_DAYS:
        errors.append(
            ConditionError(
                "period", f"분석 기간은 최소 {MINIMUM_PERIOD_DAYS}일 이상이어야 합니다."
            )
        )
    else:
        return {"startDate": start.isoformat(), "endDate": end.isoformat()}
    return None


def _parse_date(value: object, field: str, errors: list[ConditionError]) -> date | None:
    if isinstance(value, str) and _DATE.fullmatch(value):
        try:
            return date.fromisoformat(value)
        except ValueError:
            pass
    errors.append(ConditionError(field, "YYYY-MM-DD 형식의 실제 날짜를 입력하세요."))
    return None


def _weights(
    value: object, symbols: list[str], errors: list[ConditionError]
) -> ConfirmedWeights | None:
    if not isinstance(value, dict) or value.get("mode") not in WEIGHT_MODES:
        errors.append(
            ConditionError("weights.mode", "자동 또는 직접 비중을 선택하세요.")
        )
        return None
    if value["mode"] == "AUTO":
        return _auto_weights(value, symbols, errors)
    return _manual_weights(value, symbols, errors)


def _auto_weights(
    value: dict[str, object], symbols: list[str], errors: list[ConditionError]
) -> ConfirmedWeights | None:
    given = value.get("minimumWeightPercent")
    minimum = _percent(
        0 if given is None else given,
        "weights.minimumWeightPercent",
        errors,
        allow_zero=True,
    )
    if value.get("allocations"):
        errors.append(
            ConditionError(
                "weights.allocations",
                "자동 비중에서는 종목별 비중을 입력하지 않습니다.",
            )
        )
    if not symbols or minimum is None:
        return None
    equal = _HUNDRED / len(symbols)
    if minimum > equal:
        errors.append(
            ConditionError(
                "weights.minimumWeightPercent",
                f"최소 비중은 동일 비중 {equal.quantize(_CENT)}%를 넘을 수 없습니다.",
            )
        )
        return None
    return {
        "mode": "AUTO",
        "minimumWeightPercent": minimum,
        "allocations": _allocations(symbols, equal_weights(len(symbols))),
    }


def _manual_weights(
    value: dict[str, object], symbols: list[str], errors: list[ConditionError]
) -> ConfirmedWeights | None:
    allocations = value.get("allocations")
    if value.get("minimumWeightPercent") not in (None, 0):
        errors.append(
            ConditionError(
                "weights.minimumWeightPercent",
                "직접 비중에서는 최소 비중을 사용하지 않습니다.",
            )
        )
    if not isinstance(allocations, list) or not all(
        isinstance(item, dict) for item in allocations
    ):
        errors.append(
            ConditionError("weights.allocations", "종목별 비중을 입력하세요.")
        )
        return None
    if [item.get("symbol") for item in allocations] != symbols:
        errors.append(
            ConditionError(
                "weights.allocations",
                "선택한 종목과 같은 순서로 모든 종목의 비중을 입력하세요.",
            )
        )
        return None
    percents = [
        _percent(
            item.get("weightPercent"),
            f"weights.allocations[{index}].weightPercent",
            errors,
        )
        for index, item in enumerate(allocations)
    ]
    valid = [percent for percent in percents if percent is not None]
    if len(valid) != len(percents):
        return None
    if sum(valid) != _HUNDRED:
        errors.append(
            ConditionError(
                "weights.allocations", "종목별 비중의 합계는 정확히 100%여야 합니다."
            )
        )
        return None
    return {"mode": "MANUAL", "allocations": _allocations(symbols, valid)}


def _percent(
    value: object, field: str, errors: list[ConditionError], allow_zero: bool = False
) -> Decimal | None:
    parsed = _decimal(value)
    if parsed is None:
        errors.append(ConditionError(field, "비중은 숫자로 입력하세요."))
    # Check the range first: quantize() raises on values beyond the decimal context's precision.
    elif parsed < 0 or parsed > _HUNDRED or (parsed == 0 and not allow_zero):
        errors.append(
            ConditionError(
                field,
                "비중은 0 이상 100 이하여야 합니다."
                if allow_zero
                else "비중은 0보다 크고 100 이하여야 합니다.",
            )
        )
    elif parsed != parsed.quantize(_CENT):
        errors.append(
            ConditionError(field, "비중은 소수 둘째 자리까지 입력할 수 있습니다.")
        )
    else:
        return Decimal(0) if parsed == 0 else parsed  # normalizes -0
    return None


def _decimal(value: object) -> Decimal | None:
    if isinstance(value, bool) or not isinstance(value, (int, float, Decimal)):
        return None
    try:
        parsed = Decimal(str(value)) if isinstance(value, float) else Decimal(value)
    except InvalidOperation:
        return None
    return parsed if parsed.is_finite() else None


def _allocations(
    symbols: Sequence[str], percents: Sequence[Decimal]
) -> list[Allocation]:
    return [
        {"symbol": symbol, "weightPercent": percent}
        for symbol, percent in zip(symbols, percents)
    ]
