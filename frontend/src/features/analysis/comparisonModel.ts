import { notNumeric, toNumber, type Confirmed, type FieldError } from './conditionsModel';
import type { Drawdown } from './riskModel';

export const SCENARIO_TYPES = [
  { value: 'WEIGHT_ADJUSTMENT', label: '비중 조정안' },
  { value: 'CASH', label: '현금 편입' },
  { value: 'CANDIDATE', label: '후보 자산 편입' },
  { value: 'CUSTOM', label: '사용자 지정 포트폴리오' },
] as const;

export type ScenarioType = (typeof SCENARIO_TYPES)[number]['value'];

export const MAX_SCENARIOS = 5;
export const MAX_CANDIDATES = 5;
export const MAX_NAME_LENGTH = 40;
const MAX_CUSTOM_ROWS = 50;

export const scenarioLabel = (type: ScenarioType) =>
  SCENARIO_TYPES.find((item) => item.value === type)?.label ?? type;

// What the user typed for one compared portfolio; weights stay text until the request is built.
export type Row = { symbol: string; weight: string };
export type Draft = { id: number; name: string; type: ScenarioType; cash: string; rows: Row[] };

export const maxRows = (type: ScenarioType) =>
  type === 'CANDIDATE' ? MAX_CANDIDATES : MAX_CUSTOM_ROWS;

export function rowsFor(type: ScenarioType, confirmed: Confirmed): Row[] {
  if (type === 'WEIGHT_ADJUSTMENT') {
    return confirmed.weights.allocations.map((item) => ({
      symbol: item.symbol,
      weight: String(item.weightPercent),
    }));
  }
  return type === 'CASH' ? [] : [{ symbol: '', weight: '' }];
}

export function newDraft(id: number, type: ScenarioType, confirmed: Confirmed): Draft {
  return { id, name: `비교 조합 ${id}`, type, cash: '', rows: rowsFor(type, confirmed) };
}

// The server trims names (Python `strip`, which also removes U+0085); send and compare the same trimmed text.
export function cleanName(value: string) {
  return value.replace(/^[\s\u0085]+|[\s\u0085]+$/g, '');
}

export function normalizeSymbol(value: string) {
  return value.trim().toUpperCase();
}

// Weights that are not numbers cannot be sent as numbers; the user fixes them before the request.
export function inputErrors(drafts: readonly Draft[]): FieldError[] {
  return drafts.flatMap((draft, index) => {
    const prefix = `scenarios[${index}]`;
    if (draft.type === 'CASH') return notNumeric(draft.cash, `${prefix}.cashPercent`);
    const field = draft.type === 'CANDIDATE' ? 'candidates' : 'allocations';
    return draft.rows.flatMap((row, position) =>
      notNumeric(row.weight, `${prefix}.${field}[${position}].weightPercent`),
    );
  });
}

function allocations(rows: readonly Row[]) {
  return rows.map((row) => ({ symbol: row.symbol, weightPercent: toNumber(row.weight) }));
}

function scenarioBody(draft: Draft) {
  const { type } = draft;
  const name = cleanName(draft.name);
  if (type === 'CASH') return { name, type, cashPercent: toNumber(draft.cash) };
  if (type === 'CANDIDATE') return { name, type, candidates: allocations(draft.rows) };
  return { name, type, allocations: allocations(draft.rows) };
}

// The comparison request repeats the confirmed weights as entered weights, like the risk analysis.
export function comparisonRequestBody(confirmed: Confirmed, drafts: readonly Draft[]): string {
  return JSON.stringify({
    symbols: confirmed.symbols,
    period: confirmed.period,
    riskTarget: confirmed.riskTarget,
    weights: { mode: 'MANUAL', allocations: confirmed.weights.allocations },
    scenarios: drafts.map(scenarioBody),
  });
}

export type Position = { symbol: string | null; kind: 'ASSET' | 'CASH'; weightPercent: number };
export type Metrics = {
  cumulativeReturn: number;
  annualizedVolatility: number;
  maxDrawdown: Drawdown;
};
// Percentage points of a portfolio over the one it is compared with.
export type Difference = {
  cumulativeReturnPoints: number;
  annualizedVolatilityPoints: number;
  maxDrawdownPoints: number;
};
export type MatchedCash = {
  cashPercent: number;
  positions: Position[];
  metrics: Metrics;
  versusBase: Difference;
};
export type ScenarioResult = {
  name: string;
  type: ScenarioType;
  positions: Position[];
  metrics: Metrics;
  versusBase: Difference;
  matchedCash: MatchedCash | null;
  versusMatchedCash: Difference | null;
};

// What `POST /api/analysis/comparison` answers; ratios are fractions (0.1 is 10%), weights are percents.
export type ComparisonReport = {
  dataPeriod: { startDate: string; endDate: string; tradingDays: number; returnDays: number };
  base: { positions: Position[]; metrics: Metrics };
  scenarios: ScenarioResult[];
};
