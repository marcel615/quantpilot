"""Validate a shared backtest window and bounded, fixed strategy inputs."""

from dataclasses import dataclass
from datetime import date
from decimal import Decimal
import re

from conditions.portfolio import (
    Allocation,
    ConditionError,
    ConfirmedPeriod,
    InvalidConditions,
    is_symbol,
    parse_percent,
)

MAX_STRATEGIES = 6
MAX_SYMBOLS = 40
MAX_CALENDAR_DAYS = 1830
MAX_AMOUNT = Decimal("1000000000")
CENT = Decimal("0.01")
CADENCES = ("NONE", "MONTHLY", "QUARTERLY", "ANNUAL")


@dataclass(frozen=True)
class Strategy:
    name: str
    allocations: list[Allocation]
    initial_investment: Decimal
    monthly_contribution: Decimal
    rebalance: str


@dataclass(frozen=True)
class Request:
    period: ConfirmedPeriod
    strategies: list[Strategy]


def parse_request(payload: object, today: date) -> Request:
    errors: list[ConditionError] = []
    fields = payload if isinstance(payload, dict) else {}
    period = parse_period(fields.get("period"), today, errors)
    supplied = fields.get("strategies")
    strategies = []
    symbols: set[str] = set()
    if not isinstance(supplied, list) or not 1 <= len(supplied) <= MAX_STRATEGIES:
        errors.append(
            ConditionError("strategies", "비교 조합은 1개부터 6개까지 입력하세요.")
        )
    else:
        for index, item in enumerate(supplied):
            strategy = parse_strategy(item, f"strategies[{index}]", errors)
            if strategy is not None:
                strategies.append(strategy)
                symbols.update(position["symbol"] for position in strategy.allocations)
    if len(symbols) > MAX_SYMBOLS:
        errors.append(
            ConditionError(
                "strategies", "전체 비교에서 종목은 최대 40개까지 사용할 수 있습니다."
            )
        )
    if errors:
        raise InvalidConditions(errors)
    assert period is not None
    return Request(period, strategies)


def parse_period(
    value: object, today: date, errors: list[ConditionError]
) -> ConfirmedPeriod | None:
    fields = value if isinstance(value, dict) else {}
    start = parse_date(fields.get("startDate"))
    end = parse_date(fields.get("endDate"))
    if start is None:
        errors.append(ConditionError("period.startDate", "올바른 시작일을 입력하세요."))
    if end is None:
        errors.append(ConditionError("period.endDate", "올바른 종료일을 입력하세요."))
    if start is None or end is None:
        return None
    if end > today:
        errors.append(
            ConditionError(
                "period.endDate", "종료일은 뉴욕 기준 오늘 이후일 수 없습니다."
            )
        )
    elif end <= start or (end - start).days + 1 > MAX_CALENDAR_DAYS:
        errors.append(
            ConditionError(
                "period", "시작일 이후부터 최대 1,830일 범위에서 종료일을 선택하세요."
            )
        )
    else:
        return {"startDate": start.isoformat(), "endDate": end.isoformat()}
    return None


def parse_date(value: object) -> date | None:
    if isinstance(value, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
        try:
            return date.fromisoformat(value)
        except ValueError:
            pass
    return None


def parse_strategy(
    value: object, field: str, errors: list[ConditionError]
) -> Strategy | None:
    fields = value if isinstance(value, dict) else {}
    previous_error_count = len(errors)
    name = fields.get("name")
    name = name if isinstance(name, str) else ""
    if not name.strip() or len(name) > 60:
        errors.append(
            ConditionError(f"{field}.name", "조합 이름을 1~60자로 입력하세요.")
        )
    allocations = parse_allocations(
        fields.get("allocations"), f"{field}.allocations", errors
    )
    initial = parse_amount(
        fields.get("initialInvestment"), f"{field}.initialInvestment", errors
    )
    monthly = parse_amount(
        fields.get("monthlyContribution"), f"{field}.monthlyContribution", errors
    )
    if initial == 0 and monthly == 0:
        errors.append(
            ConditionError(
                field, "초기 투자금과 월 추가 투자금 중 하나는 0보다 커야 합니다."
            )
        )
    cadence = fields.get("rebalance")
    if not isinstance(cadence, str) or cadence not in CADENCES:
        errors.append(
            ConditionError(f"{field}.rebalance", "리밸런싱 주기를 선택하세요.")
        )
    if len(errors) != previous_error_count:
        return None
    assert initial is not None and monthly is not None and isinstance(cadence, str)
    return Strategy(name, allocations, initial, monthly, cadence)


def parse_allocations(
    value: object, field: str, errors: list[ConditionError]
) -> list[Allocation]:
    if not isinstance(value, list) or not 1 <= len(value) <= MAX_SYMBOLS:
        errors.append(
            ConditionError(field, "종목은 조합별로 1개부터 40개까지 입력하세요.")
        )
        return []
    result: list[Allocation] = []
    seen: set[str] = set()
    for index, item in enumerate(value):
        row = item if isinstance(item, dict) else {}
        symbol = row.get("symbol")
        if not isinstance(symbol, str) or not is_symbol(symbol):
            errors.append(
                ConditionError(f"{field}[{index}].symbol", "올바른 티커를 입력하세요.")
            )
            continue
        if symbol in seen:
            errors.append(
                ConditionError(
                    f"{field}[{index}].symbol", "같은 티커를 두 번 입력할 수 없습니다."
                )
            )
            continue
        seen.add(symbol)
        weight = parse_percent(
            row.get("weightPercent"), f"{field}[{index}].weightPercent", errors
        )
        if weight is not None:
            result.append({"symbol": symbol, "weightPercent": weight})
    if len(result) == len(value) and sum(row["weightPercent"] for row in result) != 100:
        errors.append(
            ConditionError(field, "종목 비중의 합계는 정확히 100%여야 합니다.")
        )
    return result


def parse_amount(
    value: object, field: str, errors: list[ConditionError]
) -> Decimal | None:
    if isinstance(value, (int, Decimal)) and not isinstance(value, bool):
        amount = Decimal(value)
        if (
            amount.is_finite()
            and 0 <= amount <= MAX_AMOUNT
            and amount == amount.quantize(CENT)
        ):
            return amount.copy_abs()
    errors.append(
        ConditionError(
            field, "USD 금액을 0~10억 범위에서 소수 둘째 자리까지 입력하세요."
        )
    )
    return None
