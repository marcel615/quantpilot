import { isAllocation, type Allocation } from './backtestApi';
import { isArrayOf, isRecord, isString } from '../../shared/json';
import { planWeights } from '../personal/portfolioModel';

export type RecommendationMix = { name: string; allocations: Allocation[] };
type RecommendationInput = { selectionEnd: string; mixes: RecommendationMix[] };

const isoDate = /^\d{4}-\d{2}-\d{2}$/;

export function recommendedBacktestHref(input: RecommendationInput) {
  if (
    !input.mixes.every(isMix) ||
    new Set(input.mixes.flatMap((mix) => mix.allocations.map(({ symbol }) => symbol))).size > 40
  )
    return null;
  const mixes = input.mixes.map(({ name, allocations }) => {
    const weights = planWeights(allocations.map((item) => item.weightPercent));
    return {
      name,
      allocations: allocations.map((item, index) => ({
        symbol: item.symbol,
        weightPercent: Number(weights[index]),
      })),
    };
  });
  const query = new URLSearchParams({
    recommendations: JSON.stringify({ selectionEnd: input.selectionEnd, mixes }),
  });
  return '#/analysis/backtest?' + query;
}

export function readBacktestRecommendations(hash: string): RecommendationInput | null {
  const serialized = new URLSearchParams(hash.split('?')[1]).get('recommendations');
  if (!serialized || serialized.length > 12_000) return null;
  try {
    const input: unknown = JSON.parse(serialized);
    if (
      !isRecord(input) ||
      !isString(input.selectionEnd) ||
      !isoDate.test(input.selectionEnd) ||
      !isArrayOf(input.mixes, isMix) ||
      input.mixes.length < 1 ||
      input.mixes.length > 3
    )
      return null;
    const cutoff = new Date(input.selectionEnd + 'T00:00:00Z');
    if (
      !Number.isFinite(cutoff.valueOf()) ||
      cutoff.toISOString().slice(0, 10) !== input.selectionEnd
    )
      return null;
    return { selectionEnd: input.selectionEnd, mixes: input.mixes };
  } catch {
    return null;
  }
}

function isMix(value: unknown): value is RecommendationMix {
  return (
    isRecord(value) &&
    isString(value.name) &&
    value.name.length > 0 &&
    value.name.length <= 60 &&
    isArrayOf(value.allocations, isAllocation) &&
    value.allocations.length > 0 &&
    value.allocations.length <= 40 &&
    value.allocations.every((item) => item.weightPercent > 0 && item.weightPercent <= 100)
  );
}
