import { readApiError } from '../../shared/apiError';
import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import type { Confirmed, FieldError } from './conditionsModel';
import { riskRequestBody, type HoldingRisk, type RiskReport } from './riskModel';

export type RiskOutcome =
  | { status: 'loaded'; report: RiskReport }
  | { status: 'insufficient'; errors: FieldError[] }
  | { status: 'failed'; message?: string };

const isNullable =
  <T>(check: (value: unknown) => value is T) =>
  (value: unknown): value is T | null =>
    value === null || check(value);
const isNumberOrNull = isNullable(isFiniteNumber);
const isStringOrNull = isNullable(isString);

function isDrawdown(value: unknown) {
  return (
    isRecord(value) &&
    isFiniteNumber(value.value) &&
    isStringOrNull(value.peakDate) &&
    isStringOrNull(value.troughDate)
  );
}

function isHolding(value: unknown): value is HoldingRisk {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    isFiniteNumber(value.weightPercent) &&
    isString(value.sector) &&
    isFiniteNumber(value.cumulativeReturn) &&
    isFiniteNumber(value.annualizedVolatility) &&
    isFiniteNumber(value.maxDrawdown) &&
    isNumberOrNull(value.crashDayAverageReturn) &&
    isNumberOrNull(value.crashDayDeclineRatio)
  );
}

function isSectorWeight(value: unknown) {
  return isRecord(value) && isString(value.sector) && isFiniteNumber(value.weightPercent);
}

function isReport(value: unknown, symbols: readonly string[]): value is RiskReport {
  if (!isRecord(value)) return false;
  const {
    dataPeriod,
    portfolio,
    crashDays,
    coDecline,
    holdings,
    correlation,
    sectorConcentration,
  } = value;
  return (
    isRecord(dataPeriod) &&
    isString(dataPeriod.startDate) &&
    isString(dataPeriod.endDate) &&
    isFiniteNumber(dataPeriod.tradingDays) &&
    isFiniteNumber(dataPeriod.returnDays) &&
    isRecord(portfolio) &&
    isFiniteNumber(portfolio.cumulativeReturn) &&
    isFiniteNumber(portfolio.annualizedVolatility) &&
    isDrawdown(portfolio.maxDrawdown) &&
    isRecord(crashDays) &&
    isFiniteNumber(crashDays.boundary) &&
    isFiniteNumber(crashDays.count) &&
    isNumberOrNull(crashDays.averageReturn) &&
    isNumberOrNull(crashDays.worstReturn) &&
    isStringOrNull(crashDays.worstDate) &&
    (coDecline === null ||
      (isRecord(coDecline) && isFiniteNumber(coDecline.days) && isFiniteNumber(coDecline.ratio))) &&
    Array.isArray(holdings) &&
    holdings.length === symbols.length &&
    holdings.every((item, index) => isHolding(item) && item.symbol === symbols[index]) &&
    isRecord(correlation) &&
    isArrayOf(correlation.symbols, isString) &&
    correlation.symbols.join() === symbols.join() &&
    Array.isArray(correlation.matrix) &&
    correlation.matrix.length === symbols.length &&
    correlation.matrix.every(
      (row: unknown) =>
        Array.isArray(row) && row.length === symbols.length && row.every(isNumberOrNull),
    ) &&
    isNumberOrNull(correlation.averagePairwise) &&
    isRecord(sectorConcentration) &&
    Array.isArray(sectorConcentration.sectors) &&
    sectorConcentration.sectors.length > 0 &&
    sectorConcentration.sectors.every(isSectorWeight) &&
    isSectorWeight(sectorConcentration.largestSector) &&
    isFiniteNumber(sectorConcentration.herfindahlIndex)
  );
}

export async function requestRisk(confirmed: Confirmed, signal: AbortSignal): Promise<RiskOutcome> {
  const response = await fetch('/api/analysis/risk', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: riskRequestBody(confirmed),
    signal,
  });
  if (response.ok) {
    const payload: unknown = await response.json().catch(() => undefined);
    return isReport(payload, confirmed.symbols)
      ? { status: 'loaded', report: payload }
      : { status: 'failed' };
  }
  const error = await readApiError(response);
  if (
    response.status === 422 &&
    error?.code === 'ANALYSIS_INSUFFICIENT_DATA' &&
    error.errors.length > 0
  ) {
    return { status: 'insufficient', errors: error.errors };
  }
  return { status: 'failed', message: error?.message };
}
