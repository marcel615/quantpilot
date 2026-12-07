import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import { RISK_TARGETS, type Confirmed, type FieldError } from './conditionsModel';

export type ConditionsOutcome =
  | { status: 'confirmed'; confirmed: Confirmed }
  | { status: 'rejected'; errors: FieldError[] }
  | { status: 'failed' };

function isFieldError(value: unknown): value is FieldError {
  return isRecord(value) && typeof value.field === 'string' && typeof value.message === 'string';
}

function isConfirmed(value: unknown): value is Confirmed {
  if (!isRecord(value) || !isArrayOf(value.symbols, isString)) return false;
  const { symbols } = value;
  return (
    isRecord(value.period) &&
    typeof value.period.startDate === 'string' &&
    typeof value.period.endDate === 'string' &&
    RISK_TARGETS.some(({ value: target }) => value.riskTarget === target) &&
    isRecord(value.weights) &&
    (value.weights.mode === 'AUTO' || value.weights.mode === 'MANUAL') &&
    (value.weights.minimumWeightPercent === undefined ||
      isFiniteNumber(value.weights.minimumWeightPercent)) &&
    Array.isArray(value.weights.allocations) &&
    value.weights.allocations.length === symbols.length &&
    value.weights.allocations.every(
      (item: unknown, index: number) =>
        isRecord(item) && item.symbol === symbols[index] && isFiniteNumber(item.weightPercent),
    )
  );
}

export async function submitConditions(
  body: string,
  signal: AbortSignal,
): Promise<ConditionsOutcome> {
  const response = await fetch('/api/analysis/conditions', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body,
    signal,
  });
  if (response.ok) {
    const payload: unknown = await response.json();
    if (isConfirmed(payload)) return { status: 'confirmed', confirmed: payload };
  } else if (response.status === 400) {
    const payload: unknown = await response.json();
    if (isRecord(payload) && isArrayOf(payload.errors, isFieldError) && payload.errors.length > 0) {
      return { status: 'rejected', errors: payload.errors };
    }
  }
  return { status: 'failed' };
}
