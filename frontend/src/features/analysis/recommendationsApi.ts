import { readApiError } from '../../shared/apiError';
import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import { parseSymbol } from '../../shared/symbols';
import { isConfirmed } from './conditionsApi';
import type { Confirmed } from './conditionsModel';
import { isDataPeriod, isPortfolio, isScenarioResult } from './comparisonApi';
import type { ComparisonReport, ScenarioResult, Difference } from './comparisonModel';

const profiles = ['RETURN', 'BALANCED', 'STABILITY'] as const;
type Candidate = ScenarioResult & { versusMatchedCash: Difference };
export type Recommendation = {
  profile: (typeof profiles)[number];
  symbol: string;
  weightPercent: number;
  returnRank: number;
  drawdownRank: number;
  selection: Candidate;
  validation: Candidate | null;
  longTerm: { years: number; cumulativeReturn: number | null; maxDrawdown: number | null }[];
};
export type RecommendationReport = {
  status: 'OK' | 'NO_MATCH' | 'INSUFFICIENT_DATA';
  selectionPeriod: ComparisonReport['dataPeriod'];
  validationPeriod: ComparisonReport['dataPeriod'];
  selectionBase: ComparisonReport['base'];
  validationBase: ComparisonReport['base'];
  pools: { size: number; available: number; qualified: number }[];
  recommendations: Recommendation[];
};
const count = (n: unknown): n is number => isFiniteNumber(n) && Number.isInteger(n) && n >= 0;
function isCandidate(value: unknown, symbol: string, weight: number) {
  return (
    isRecord(value) &&
    isString(value.name) &&
    isScenarioResult(value, { name: value.name, type: 'CANDIDATE' }) &&
    isRecord(value.matchedCash) &&
    value.matchedCash.cashPercent === weight &&
    Array.isArray(value.positions) &&
    value.positions.some(
      (p: unknown) => isRecord(p) && p.symbol === symbol && p.weightPercent === weight,
    )
  );
}
function isRecommendation(item: unknown): item is Recommendation {
  if (!isRecord(item)) return false;
  const { symbol, weightPercent, selection, validation, longTerm } = item;
  return (
    profiles.some((p) => item.profile === p) &&
    isString(symbol) &&
    parseSymbol(symbol) !== null &&
    isFiniteNumber(weightPercent) &&
    [10, 15, 20].includes(weightPercent) &&
    count(item.returnRank) &&
    item.returnRank > 0 &&
    count(item.drawdownRank) &&
    item.drawdownRank > 0 &&
    isCandidate(selection, symbol, weightPercent) &&
    (validation === null || isCandidate(validation, symbol, weightPercent)) &&
    Array.isArray(longTerm) &&
    longTerm.length === 2 &&
    [3, 5].every((years) =>
      longTerm.some(
        (row: unknown) =>
          isRecord(row) &&
          row.years === years &&
          ((row.cumulativeReturn === null && row.maxDrawdown === null) ||
            (isFiniteNumber(row.cumulativeReturn) && isFiniteNumber(row.maxDrawdown))),
      ),
    )
  );
}
function isReport(data: unknown, expected: Confirmed): data is RecommendationReport {
  if (!isRecord(data)) return false;
  const { conditions, selectionBase, validationBase, pools, recommendations, status } = data;
  return (
    isConfirmed(conditions) &&
    conditions.symbols.join() === expected.symbols.join() &&
    conditions.riskTarget === expected.riskTarget &&
    conditions.period.startDate === expected.period.startDate &&
    conditions.period.endDate === expected.period.endDate &&
    conditions.weights.mode === expected.weights.mode &&
    (conditions.weights.minimumWeightPercent ?? 0) ===
      (expected.weights.minimumWeightPercent ?? 0) &&
    conditions.weights.allocations.every(
      (row, i) => row.weightPercent === expected.weights.allocations[i]?.weightPercent,
    ) &&
    isDataPeriod(data.selectionPeriod) &&
    isDataPeriod(data.validationPeriod) &&
    isRecord(selectionBase) &&
    isPortfolio(selectionBase) &&
    isRecord(validationBase) &&
    isPortfolio(validationBase) &&
    Array.isArray(pools) &&
    pools.length === 2 &&
    [35, 50].every((size) =>
      pools.some(
        (pool: unknown) =>
          isRecord(pool) &&
          pool.size === size &&
          count(pool.available) &&
          pool.available <= size &&
          count(pool.qualified),
      ),
    ) &&
    isArrayOf(recommendations, isRecommendation) &&
    (status === 'OK'
      ? recommendations.length === 3 &&
        profiles.every((p) =>
          recommendations.some((r) => r.profile === p && !expected.symbols.includes(r.symbol)),
        )
      : (status === 'NO_MATCH' || status === 'INSUFFICIENT_DATA') && recommendations.length === 0)
  );
}

export type Outcome =
  { status: 'loaded'; report: RecommendationReport } | { status: 'failed'; message?: string };
export async function requestRecommendations(
  confirmed: Confirmed,
  signal: AbortSignal,
): Promise<Outcome> {
  const { weights } = confirmed;
  const response = await fetch('/api/analysis/recommendations', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    signal,
    body: JSON.stringify({
      ...confirmed,
      weights:
        weights.mode === 'AUTO'
          ? { mode: 'AUTO', minimumWeightPercent: weights.minimumWeightPercent ?? 0 }
          : { mode: 'MANUAL', allocations: weights.allocations },
    }),
  });
  if (response.ok) {
    const data: unknown = await response.json();
    return isReport(data, confirmed) ? { status: 'loaded', report: data } : { status: 'failed' };
  }
  const error = await readApiError(response);
  if (response.status === 422 && error?.code === 'ANALYSIS_INSUFFICIENT_DATA')
    return {
      status: 'failed',
      message: '기존 조합의 가격 데이터가 부족합니다. 분석 기간이나 종목을 변경해 주세요.',
    };
  return { status: 'failed', message: error?.message };
}
