import type { FieldError } from '../../shared/apiError';
import type { InstrumentSymbol } from '../../shared/symbols';

export const RISK_TARGETS = [
  { value: 'MAX_DRAWDOWN', label: '최대 낙폭' },
  { value: 'CRASH_DAY_LOSS', label: '급락일 손실' },
  { value: 'VOLATILITY', label: '변동성' },
] as const;

export type RiskTarget = (typeof RISK_TARGETS)[number]['value'];
export type WeightMode = 'AUTO' | 'MANUAL';
export type { FieldError };
type Period = { startDate: string; endDate: string };

type Allocation = { symbol: string; weightPercent: number };
export type Confirmed = {
  symbols: string[];
  period: Period;
  riskTarget: RiskTarget;
  weights: { mode: WeightMode; minimumWeightPercent?: number; allocations: Allocation[] };
};

export type ConditionsRequest = {
  symbols: readonly InstrumentSymbol[];
  period: Period;
  riskTarget: RiskTarget;
  weights:
    | { mode: 'AUTO'; minimumWeightPercent: number | null }
    | { mode: 'MANUAL'; allocations: Array<{ symbol: string; weightPercent: number | null }> };
};

function isoDate(date: Date) {
  return date.toISOString().slice(0, 10);
}

export function defaultPeriod() {
  const end = new Date();
  const start = new Date(Date.UTC(end.getUTCFullYear() - 3, end.getUTCMonth(), end.getUTCDate()));
  return { startDate: isoDate(start), endDate: isoDate(end) };
}

export function equalWeights(count: number) {
  if (count === 0) return [];
  const cents = 10000;
  const base = Math.floor(cents / count);
  const extra = cents % count;
  return Array.from({ length: count }, (_, index) =>
    ((base + (index < extra ? 1 : 0)) / 100).toFixed(2),
  );
}

const DECIMAL_TEXT = /^-?\d{1,9}(\.\d{1,9})?$/;

export function toNumber(text: string | undefined) {
  const value = (text ?? '').trim();
  return DECIMAL_TEXT.test(value) ? Number(value) : null;
}

export function notNumeric(text: string | undefined, field: string): FieldError[] {
  return (text ?? '').trim() !== '' && toNumber(text) === null
    ? [{ field, message: '비중은 숫자로 입력하세요.' }]
    : [];
}
