import { readApiError } from '../../shared/apiError';
import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';

export const cadences = {
  NONE: '사용 안 함',
  MONTHLY: '매월',
  QUARTERLY: '매분기',
  ANNUAL: '매년',
} as const;
export type Cadence = keyof typeof cadences;
export type Allocation = { symbol: string; weightPercent: number };
export type Strategy = {
  name: string;
  allocations: Allocation[];
  initialInvestment: number;
  monthlyContribution: number;
  rebalance: Cadence;
};
type Period = { startDate: string; endDate: string };
export type BacktestRequest = { period: Period; strategies: Strategy[] };
type Point = { date: string; value: number };
export type Result = Strategy & {
  finalValue: number;
  investedCapital: number;
  profitLoss: number;
  timeWeightedReturn: number;
  maxDrawdown: number;
  values: Point[];
};
export type Report = { dataPeriod: Period & { tradingDays: number }; strategies: Result[] };

export function isAllocation(value: unknown): value is Allocation {
  return isRecord(value) && isString(value.symbol) && isFiniteNumber(value.weightPercent);
}

function isPoint(value: unknown): value is Point {
  return isRecord(value) && isString(value.date) && isFiniteNumber(value.value);
}

function isResult(value: unknown): value is Result {
  return (
    isRecord(value) &&
    isString(value.name) &&
    isArrayOf(value.allocations, isAllocation) &&
    isFiniteNumber(value.initialInvestment) &&
    isFiniteNumber(value.monthlyContribution) &&
    isString(value.rebalance) &&
    Object.hasOwn(cadences, value.rebalance) &&
    isFiniteNumber(value.finalValue) &&
    isFiniteNumber(value.investedCapital) &&
    isFiniteNumber(value.profitLoss) &&
    isFiniteNumber(value.timeWeightedReturn) &&
    isFiniteNumber(value.maxDrawdown) &&
    isArrayOf(value.values, isPoint)
  );
}

function isReport(value: unknown, request: BacktestRequest): value is Report {
  if (!isRecord(value) || !isRecord(value.dataPeriod)) return false;
  const { startDate, endDate, tradingDays } = value.dataPeriod;
  if (!isString(startDate) || !isString(endDate) || !isFiniteNumber(tradingDays) || tradingDays < 2)
    return false;
  return (
    isArrayOf(value.strategies, isResult) &&
    value.strategies.length === request.strategies.length &&
    value.strategies.every(
      (result, index) =>
        result.name === request.strategies[index].name &&
        result.values.length === tradingDays &&
        result.values[0].date === startDate &&
        result.values.at(-1)?.date === endDate,
    )
  );
}

export async function runBacktest(request: BacktestRequest, signal: AbortSignal) {
  const response = await fetch('/api/analysis/backtest', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
    signal,
  });
  if (!response.ok) {
    const error = await readApiError(response);
    return { status: 'error', error } as const;
  }
  const payload: unknown = await response.json();
  if (!isReport(payload, request)) throw new Error('Incomplete backtest report');
  return { status: 'ready', report: payload } as const;
}
