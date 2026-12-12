import { readApiError } from '../../shared/apiError';
import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import type { Confirmed, FieldError } from './conditionsModel';
import {
  cleanName,
  comparisonRequestBody,
  type ComparisonReport,
  type Difference,
  type Draft,
  type Metrics,
  type Position,
} from './comparisonModel';

export type ComparisonOutcome =
  | { status: 'loaded'; report: ComparisonReport }
  | { status: 'invalid'; errors: FieldError[] }
  | { status: 'insufficient'; errors: FieldError[] }
  | { status: 'failed'; message?: string };

const isStringOrNull = (value: unknown): value is string | null =>
  value === null || isString(value);

function isPosition(value: unknown): value is Position {
  return (
    isRecord(value) &&
    isFiniteNumber(value.weightPercent) &&
    ((value.kind === 'ASSET' && isString(value.symbol)) ||
      (value.kind === 'CASH' && value.symbol === null))
  );
}

function isMetrics(value: unknown): value is Metrics {
  return (
    isRecord(value) &&
    isFiniteNumber(value.cumulativeReturn) &&
    isFiniteNumber(value.annualizedVolatility) &&
    isRecord(value.maxDrawdown) &&
    isFiniteNumber(value.maxDrawdown.value) &&
    isStringOrNull(value.maxDrawdown.peakDate) &&
    isStringOrNull(value.maxDrawdown.troughDate)
  );
}

function isDifference(value: unknown): value is Difference {
  return (
    isRecord(value) &&
    isFiniteNumber(value.cumulativeReturnPoints) &&
    isFiniteNumber(value.annualizedVolatilityPoints) &&
    isFiniteNumber(value.maxDrawdownPoints)
  );
}

export const isPortfolio = (value: Record<string, unknown>) =>
  isArrayOf(value.positions, isPosition) && value.positions.length > 0 && isMetrics(value.metrics);

function isMatchedCash(value: unknown) {
  return (
    isRecord(value) &&
    isFiniteNumber(value.cashPercent) &&
    isPortfolio(value) &&
    isDifference(value.versusBase)
  );
}

// A scenario answers with the name and type that were sent; only a candidate carries the same-sized cash comparison.
export function isScenarioResult(value: unknown, draft: Pick<Draft, 'type' | 'name'>) {
  if (!isRecord(value)) return false;
  const candidate = draft.type === 'CANDIDATE';
  return (
    isString(value.name) &&
    cleanName(value.name) === cleanName(draft.name) &&
    value.type === draft.type &&
    isPortfolio(value) &&
    isDifference(value.versusBase) &&
    (candidate
      ? isMatchedCash(value.matchedCash) && isDifference(value.versusMatchedCash)
      : value.matchedCash === null && value.versusMatchedCash === null)
  );
}

export function isDataPeriod(dataPeriod: unknown) {
  return (
    isRecord(dataPeriod) &&
    isString(dataPeriod.startDate) &&
    isString(dataPeriod.endDate) &&
    isFiniteNumber(dataPeriod.tradingDays) &&
    isFiniteNumber(dataPeriod.returnDays)
  );
}

function isReport(value: unknown, drafts: readonly Draft[]): value is ComparisonReport {
  if (!isRecord(value)) return false;
  const { dataPeriod, base, scenarios } = value;
  return (
    isDataPeriod(dataPeriod) &&
    isRecord(base) &&
    isPortfolio(base) &&
    Array.isArray(scenarios) &&
    scenarios.length === drafts.length &&
    scenarios.every((item, index) => isScenarioResult(item, drafts[index]))
  );
}

export async function requestComparison(
  confirmed: Confirmed,
  drafts: readonly Draft[],
  signal: AbortSignal,
): Promise<ComparisonOutcome> {
  const response = await fetch('/api/analysis/comparison', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: comparisonRequestBody(confirmed, drafts),
    signal,
  });
  if (response.ok) {
    const payload: unknown = await response.json().catch(() => undefined);
    return isReport(payload, drafts) ? { status: 'loaded', report: payload } : { status: 'failed' };
  }
  const error = await readApiError(response);
  if (error && error.errors.length > 0) {
    if (response.status === 400 && error.code === 'ANALYSIS_INVALID_CONDITIONS') {
      return { status: 'invalid', errors: error.errors };
    }
    if (response.status === 422 && error.code === 'ANALYSIS_INSUFFICIENT_DATA') {
      return { status: 'insufficient', errors: error.errors };
    }
  }
  return { status: 'failed', message: error?.message };
}
