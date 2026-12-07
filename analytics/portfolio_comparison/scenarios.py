"""Validate comparison scenarios and turn each into the positions it holds."""

from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from decimal import Decimal
from typing import Final

from conditions.portfolio import (
    ConditionError,
    ConfirmedConditions,
    InvalidConditions,
    is_symbol,
    parse_percent,
)

MAX_SCENARIOS: Final = 5
MAX_CANDIDATES: Final = 5
MAX_NAME_LENGTH: Final = 40
MAX_COMPARISON_SYMBOLS: Final = 50
SCENARIO_TYPES: Final = ("WEIGHT_ADJUSTMENT", "CASH", "CANDIDATE", "CUSTOM")

_HUNDRED = Decimal(100)
_ZERO = Decimal(0)


@dataclass(frozen=True)
class Position:
    """A share of the portfolio; `symbol` is None for the virtual cash."""

    symbol: str | None
    weight_percent: Decimal


@dataclass(frozen=True)
class Scenario:
    name: str
    type: str
    positions: tuple[Position, ...]
    # The weight a same-sized cash comparison takes from the base portfolio (candidate scenarios only).
    matched_cash_percent: Decimal | None
    # Request field of the first mention of every symbol this scenario brings in.
    symbol_fields: Mapping[str, str]


def base_positions(base: ConfirmedConditions) -> tuple[Position, ...]:
    return _scaled_base(base, _ZERO)


def cash_position(
    base: ConfirmedConditions, cash_percent: Decimal
) -> tuple[Position, ...]:
    """The base weights scaled down to make room for `cash_percent` of cash."""
    return (*_scaled_base(base, cash_percent), Position(None, cash_percent))


def parse_scenarios(value: object, base: ConfirmedConditions) -> list[Scenario]:
    """The requested scenarios, or InvalidConditions listing every problem found."""
    errors: list[ConditionError] = []
    if not isinstance(value, list) or not value:
        raise InvalidConditions(
            [ConditionError("scenarios", "비교할 조합을 하나 이상 추가하세요.")]
        )
    if len(value) > MAX_SCENARIOS:
        raise InvalidConditions(
            [
                ConditionError(
                    "scenarios",
                    f"비교 조합은 최대 {MAX_SCENARIOS}개까지 추가할 수 있습니다.",
                )
            ]
        )
    scenarios: list[Scenario] = []
    names: set[str] = set()
    for index, item in enumerate(value):
        scenario = _scenario(item, index, base, names, errors)
        if scenario is not None:
            scenarios.append(scenario)
    if not errors:
        total = _all_symbols(base, scenarios)
        if len(total) > MAX_COMPARISON_SYMBOLS:
            errors.append(
                ConditionError(
                    "scenarios",
                    f"기존 조합과 비교 조합의 종목은 합쳐서 최대 {MAX_COMPARISON_SYMBOLS}개까지 사용할 수 있습니다.",
                )
            )
    if errors:
        raise InvalidConditions(errors)
    return scenarios


def comparison_symbols(
    base: ConfirmedConditions, scenarios: Sequence[Scenario]
) -> tuple[list[str], dict[str, str]]:
    """Every symbol to price, base symbols first, with the request field to blame for missing prices."""
    fields = {
        symbol: f"symbols[{index}]" for index, symbol in enumerate(base["symbols"])
    }
    for scenario in scenarios:
        for symbol, field in scenario.symbol_fields.items():
            fields.setdefault(symbol, field)
    return list(fields), fields


def _all_symbols(base: ConfirmedConditions, scenarios: Sequence[Scenario]) -> list[str]:
    return comparison_symbols(base, scenarios)[0]


def _scenario(
    item: object,
    index: int,
    base: ConfirmedConditions,
    names: set[str],
    errors: list[ConditionError],
) -> Scenario | None:
    prefix = f"scenarios[{index}]"
    if not isinstance(item, dict):
        errors.append(ConditionError(prefix, "비교 조합은 객체여야 합니다."))
        return None
    before = len(errors)
    name = _name(item.get("name"), f"{prefix}.name", names, errors)
    kind = item.get("type")
    if not isinstance(kind, str) or kind not in SCENARIO_TYPES:
        errors.append(
            ConditionError(f"{prefix}.type", "비교 조합의 유형을 선택하세요.")
        )
        return None
    allowed = {"CASH": "cashPercent", "CANDIDATE": "candidates"}.get(
        kind, "allocations"
    )
    for other in ("cashPercent", "candidates", "allocations"):
        if other != allowed and item.get(other) is not None:
            errors.append(
                ConditionError(
                    f"{prefix}.{other}", "이 유형에서는 사용하지 않는 항목입니다."
                )
            )
    positions: tuple[Position, ...] = ()
    matched: Decimal | None = None
    fields: dict[str, str] = {}
    if kind == "CASH":
        percent = parse_percent(
            item.get("cashPercent"), f"{prefix}.cashPercent", errors
        )
        if percent is not None and percent >= _HUNDRED:
            errors.append(
                ConditionError(
                    f"{prefix}.cashPercent", "현금 비중은 100% 미만이어야 합니다."
                )
            )
        elif percent is not None:
            positions = cash_position(base, percent)
    elif kind == "CANDIDATE":
        candidates = _allocations(
            item.get("candidates"), f"{prefix}.candidates", errors, MAX_CANDIDATES
        )
        if candidates is not None:
            known = set(base["symbols"])
            for position_index, position in enumerate(candidates):
                if position.symbol in known:
                    errors.append(
                        ConditionError(
                            f"{prefix}.candidates[{position_index}].symbol",
                            "기존 조합에 있는 종목은 후보로 추가할 수 없습니다. 비중 조정안을 사용하세요.",
                        )
                    )
            total = sum((position.weight_percent for position in candidates), _ZERO)
            if total >= _HUNDRED:
                errors.append(
                    ConditionError(
                        f"{prefix}.candidates",
                        "후보 비중의 합계는 100% 미만이어야 기존 조합이 남습니다.",
                    )
                )
            if len(errors) == before:
                matched = total
                positions = (*_scaled_base(base, total), *candidates)
                fields = {
                    str(
                        position.symbol
                    ): f"{prefix}.candidates[{position_index}].symbol"
                    for position_index, position in enumerate(candidates)
                }
    else:
        given = _allocations(
            item.get("allocations"),
            f"{prefix}.allocations",
            errors,
            MAX_COMPARISON_SYMBOLS,
        )
        if given is not None:
            total = sum((position.weight_percent for position in given), _ZERO)
            if total != _HUNDRED:
                errors.append(
                    ConditionError(
                        f"{prefix}.allocations",
                        "종목별 비중의 합계는 정확히 100%여야 합니다.",
                    )
                )
            if (
                kind == "WEIGHT_ADJUSTMENT"
                and [position.symbol for position in given] != base["symbols"]
            ):
                errors.append(
                    ConditionError(
                        f"{prefix}.allocations",
                        "기존 조합과 같은 종목을 같은 순서로 입력하세요.",
                    )
                )
            if len(errors) == before:
                positions = tuple(given)
                fields = {
                    str(
                        position.symbol
                    ): f"{prefix}.allocations[{position_index}].symbol"
                    for position_index, position in enumerate(given)
                }
    if len(errors) != before or name is None:
        return None
    return Scenario(name, kind, positions, matched, fields)


def _name(
    value: object, field: str, names: set[str], errors: list[ConditionError]
) -> str | None:
    text = value.strip() if isinstance(value, str) else ""
    if not text or len(text) > MAX_NAME_LENGTH:
        errors.append(
            ConditionError(
                field, f"조합 이름은 1자 이상 {MAX_NAME_LENGTH}자 이하로 입력하세요."
            )
        )
        return None
    if text in names:
        errors.append(ConditionError(field, "조합 이름은 서로 달라야 합니다."))
        return None
    names.add(text)
    return text


def _allocations(
    value: object, field: str, errors: list[ConditionError], limit: int
) -> list[Position] | None:
    """Distinct symbols with weights above zero; None after recording the problems."""
    if not isinstance(value, list) or not value:
        errors.append(ConditionError(field, "종목과 비중을 입력하세요."))
        return None
    if len(value) > limit:
        errors.append(
            ConditionError(field, f"종목은 최대 {limit}개까지 입력할 수 있습니다.")
        )
        return None
    problems = len(errors)
    positions: list[Position] = []
    seen: set[str] = set()
    for index, entry in enumerate(value):
        if not isinstance(entry, dict):
            errors.append(
                ConditionError(f"{field}[{index}]", "종목과 비중을 입력하세요.")
            )
            continue
        symbol = entry.get("symbol")
        weight = parse_percent(
            entry.get("weightPercent"), f"{field}[{index}].weightPercent", errors
        )
        if not is_symbol(symbol):
            errors.append(
                ConditionError(
                    f"{field}[{index}].symbol", "종목 티커 형식이 올바르지 않습니다."
                )
            )
        elif symbol in seen:
            errors.append(
                ConditionError(
                    f"{field}[{index}].symbol",
                    "같은 종목을 중복해서 입력할 수 없습니다.",
                )
            )
        elif weight is not None:
            seen.add(str(symbol))
            positions.append(Position(str(symbol), weight))
    return positions if len(errors) == problems else None


def _scaled_base(
    base: ConfirmedConditions, taken_percent: Decimal
) -> tuple[Position, ...]:
    keep = (_HUNDRED - taken_percent) / _HUNDRED
    return tuple(
        Position(allocation["symbol"], allocation["weightPercent"] * keep)
        for allocation in base["weights"]["allocations"]
    )
