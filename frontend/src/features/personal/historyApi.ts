import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import { call } from './client';
import { isPortfolioRecord, type Portfolio, type PortfolioItem } from './portfolioApi';

// ----- change history -----

export const REASONS = {
  BASELINE: '이력 기록 시작 시점의 구성',
  CREATED: '처음 저장',
  CONVERTED: '투자 계획에서 전환',
  EDITED: '직접 수정',
  TRADE: '매수·매도 거래 반영',
  REBALANCING: '리밸런싱 반영',
  CORRECTION: '입력 정정',
  REANALYSIS: '재분석 승인',
} as const;
export type Reason = keyof typeof REASONS;
// What a person can pick when saving holdings; the others are written by the service itself.
export const CHOOSABLE_REASONS = ['TRADE', 'REBALANCING', 'CORRECTION', 'EDITED'] as const;
export type ChoosableReason = (typeof CHOOSABLE_REASONS)[number];

export type Change = { symbol: string; before: PortfolioItem | null; after: PortfolioItem | null };
export type Revision = {
  number: number;
  reason: Reason;
  memo: string | null;
  name: string;
  previousName: string | null;
  createdAt: string;
  reanalysisId: string | null;
  current: boolean;
  first: boolean;
  items: PortfolioItem[];
  changes: Change[];
};
export type DecisionStatus = 'PENDING' | 'APPROVED' | 'REJECTED';
export type ReanalysisEntry = {
  id: string;
  status: DecisionStatus;
  periodStart: string;
  periodEnd: string;
  chosenProfile: string | null;
  createdAt: string;
  decidedAt: string | null;
};
export type HistoryPage = {
  portfolio: Portfolio;
  revisions: Revision[];
  reanalyses: ReanalysisEntry[];
  nextBefore: number | null;
};

// The service leaves out what is empty, so a missing field and null mean the same.
const isNullableString = (value: unknown): value is string | null | undefined =>
  value === null || value === undefined || isString(value);
const isStatus = (value: unknown): value is DecisionStatus =>
  value === 'PENDING' || value === 'APPROVED' || value === 'REJECTED';

function isItem(value: unknown): value is PortfolioItem {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    [value.targetWeightPercent, value.quantity, value.averagePrice].every(
      (field) => field === undefined || field === null || isFiniteNumber(field),
    )
  );
}
const isOptionalItem = (value: unknown): value is PortfolioItem | null | undefined =>
  value === null || value === undefined || isItem(value);

function isChange(value: unknown): value is Change {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    isOptionalItem(value.before) &&
    isOptionalItem(value.after) &&
    (value.before ?? value.after) !== undefined &&
    (value.before ?? value.after) !== null
  );
}

function isRevision(value: unknown): value is Revision {
  return (
    isRecord(value) &&
    isFiniteNumber(value.number) &&
    isString(value.reason) &&
    Object.hasOwn(REASONS, value.reason) &&
    isNullableString(value.memo) &&
    isString(value.name) &&
    isNullableString(value.previousName) &&
    isString(value.createdAt) &&
    isNullableString(value.reanalysisId) &&
    typeof value.current === 'boolean' &&
    typeof value.first === 'boolean' &&
    isArrayOf(value.items, isItem) &&
    isArrayOf(value.changes, isChange)
  );
}

function isEntry(value: unknown): value is ReanalysisEntry {
  return (
    isRecord(value) &&
    isString(value.id) &&
    isStatus(value.status) &&
    isString(value.periodStart) &&
    isString(value.periodEnd) &&
    isNullableString(value.chosenProfile) &&
    isString(value.createdAt) &&
    isNullableString(value.decidedAt)
  );
}

function isHistoryPage(value: unknown): value is HistoryPage {
  return (
    isRecord(value) &&
    isPortfolioRecord(value.portfolio) &&
    isArrayOf(value.revisions, isRevision) &&
    isArrayOf(value.reanalyses, isEntry) &&
    (value.nextBefore === null ||
      value.nextBefore === undefined ||
      (isFiniteNumber(value.nextBefore) && Number.isInteger(value.nextBefore)))
  );
}

const base = (id: string) => '/api/portfolios/' + encodeURIComponent(id);

export const loadHistory = (id: string, before: number | null, signal: AbortSignal) =>
  call(
    'GET',
    `${base(id)}/history${before === null ? '' : `?before=${before}`}`,
    undefined,
    isHistoryPage,
    signal,
  );

// ----- performance after a change -----

type Metrics = {
  cumulativeReturn: number;
  annualizedVolatility: number;
  maxDrawdown: { value: number };
};
type Side = {
  positions: { symbol: string; weightPercent: number }[];
  baseValue?: number | null;
  endValue?: number | null;
  profitLoss?: number | null;
  metrics: Metrics;
};
export type FollowUp = {
  revision: number;
  changedAt: string;
  until: string | null;
  report: {
    basis: 'WEIGHT' | 'QUANTITY';
    baseDate: string;
    endDate: string;
    endReason: 'LATEST' | 'NEXT_CHANGE';
    tradingDays: number;
    returnDays: number;
    kept: Side;
    changed: Side;
    difference: {
      cumulativeReturnPoints: number;
      annualizedVolatilityPoints: number;
      maxDrawdownPoints: number;
    };
    netTrade?: number | null;
    values: { date: string; kept: number; changed: number }[];
  };
};

function isMetrics(value: unknown): value is Metrics {
  return (
    isRecord(value) &&
    isFiniteNumber(value.cumulativeReturn) &&
    isFiniteNumber(value.annualizedVolatility) &&
    isRecord(value.maxDrawdown) &&
    isFiniteNumber(value.maxDrawdown.value)
  );
}

const isOptionalNumber = (value: unknown): value is number | null | undefined =>
  value === null || value === undefined || isFiniteNumber(value);

function isSide(value: unknown): value is Side {
  return (
    isRecord(value) &&
    isArrayOf(
      value.positions,
      (item): item is Side['positions'][number] =>
        isRecord(item) && isString(item.symbol) && isFiniteNumber(item.weightPercent),
    ) &&
    [value.baseValue, value.endValue, value.profitLoss].every(isOptionalNumber) &&
    isMetrics(value.metrics)
  );
}

function isFollowUp(value: unknown): value is FollowUp {
  if (!isRecord(value) || !isRecord(value.report)) return false;
  const { report } = value;
  const { difference } = report;
  return (
    isFiniteNumber(value.revision) &&
    isString(value.changedAt) &&
    isNullableString(value.until) &&
    (report.basis === 'WEIGHT' || report.basis === 'QUANTITY') &&
    isString(report.baseDate) &&
    isString(report.endDate) &&
    (report.endReason === 'LATEST' || report.endReason === 'NEXT_CHANGE') &&
    isFiniteNumber(report.tradingDays) &&
    isFiniteNumber(report.returnDays) &&
    isSide(report.kept) &&
    isSide(report.changed) &&
    isRecord(difference) &&
    isFiniteNumber(difference.cumulativeReturnPoints) &&
    isFiniteNumber(difference.annualizedVolatilityPoints) &&
    isFiniteNumber(difference.maxDrawdownPoints) &&
    isOptionalNumber(report.netTrade) &&
    isArrayOf(
      report.values,
      (point): point is FollowUp['report']['values'][number] =>
        isRecord(point) &&
        isString(point.date) &&
        isFiniteNumber(point.kept) &&
        isFiniteNumber(point.changed),
    ) &&
    report.values.length === report.tradingDays
  );
}

export const loadFollowUp = (id: string, revision: number, signal: AbortSignal) =>
  call('GET', `${base(id)}/revisions/${revision}/follow-up`, undefined, isFollowUp, signal);

// ----- reanalysis of an investment plan -----

export type Weight = { symbol: string; currentPercent: number | null; proposedPercent: number };
export type Proposal = {
  profile: 'RETURN' | 'BALANCED' | 'STABILITY';
  symbol: string;
  weightPercent: number;
  applicable: boolean;
  unavailableReason: string | null;
  weights: Weight[];
};
type Candidate = {
  metrics: Metrics;
  versusBase: {
    cumulativeReturnPoints: number;
    annualizedVolatilityPoints: number;
    maxDrawdownPoints: number;
  };
};
export type Recommended = {
  profile: string;
  symbol: string;
  weightPercent: number;
  selection: Candidate;
  validation: Candidate | null;
};
export type ReanalysisResult = {
  recommendation: {
    status: 'OK' | 'NO_MATCH' | 'INSUFFICIENT_DATA';
    selectionPeriod: { startDate: string; endDate: string };
    validationPeriod: { startDate: string; endDate: string };
    selectionBase: { metrics: Metrics };
    validationBase: { metrics: Metrics };
    recommendations: Recommended[];
  };
  current: Weight[];
  proposals: Proposal[];
};
export type Reanalysis = {
  id: string;
  status: DecisionStatus;
  baseRevision: number;
  periodStart: string;
  periodEnd: string;
  chosenProfile: string | null;
  createdAt: string;
  decidedAt: string | null;
  result: ReanalysisResult;
};
export type Outcome = { reanalysis: Reanalysis; portfolio: Portfolio };

const profiles = ['RETURN', 'BALANCED', 'STABILITY'];

function isWeight(value: unknown): value is Weight {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    (value.currentPercent === null ||
      value.currentPercent === undefined ||
      isFiniteNumber(value.currentPercent)) &&
    isFiniteNumber(value.proposedPercent)
  );
}

function isProposal(value: unknown): value is Proposal {
  return (
    isRecord(value) &&
    isString(value.profile) &&
    profiles.includes(value.profile) &&
    isString(value.symbol) &&
    isFiniteNumber(value.weightPercent) &&
    typeof value.applicable === 'boolean' &&
    isNullableString(value.unavailableReason) &&
    isArrayOf(value.weights, isWeight)
  );
}

function isCandidate(value: unknown): value is Candidate {
  return (
    isRecord(value) &&
    isMetrics(value.metrics) &&
    isRecord(value.versusBase) &&
    isFiniteNumber(value.versusBase.cumulativeReturnPoints) &&
    isFiniteNumber(value.versusBase.annualizedVolatilityPoints) &&
    isFiniteNumber(value.versusBase.maxDrawdownPoints)
  );
}

function isRecommended(value: unknown): value is Recommended {
  return (
    isRecord(value) &&
    isString(value.profile) &&
    isString(value.symbol) &&
    isFiniteNumber(value.weightPercent) &&
    isCandidate(value.selection) &&
    (value.validation === null || value.validation === undefined || isCandidate(value.validation))
  );
}

const isWindow = (value: unknown) =>
  isRecord(value) && isString(value.startDate) && isString(value.endDate);
const isBase = (value: unknown) => isRecord(value) && isMetrics(value.metrics);

function isResult(value: unknown): value is ReanalysisResult {
  if (!isRecord(value) || !isRecord(value.recommendation)) return false;
  const { recommendation } = value;
  return (
    (recommendation.status === 'OK' ||
      recommendation.status === 'NO_MATCH' ||
      recommendation.status === 'INSUFFICIENT_DATA') &&
    isWindow(recommendation.selectionPeriod) &&
    isWindow(recommendation.validationPeriod) &&
    isBase(recommendation.selectionBase) &&
    isBase(recommendation.validationBase) &&
    isArrayOf(recommendation.recommendations, isRecommended) &&
    isArrayOf(value.current, isWeight) &&
    isArrayOf(value.proposals, isProposal)
  );
}

function isReanalysis(value: unknown): value is Reanalysis {
  return (
    isRecord(value) &&
    isString(value.id) &&
    isStatus(value.status) &&
    isFiniteNumber(value.baseRevision) &&
    isString(value.periodStart) &&
    isString(value.periodEnd) &&
    isNullableString(value.chosenProfile) &&
    isString(value.createdAt) &&
    isNullableString(value.decidedAt) &&
    isResult(value.result)
  );
}

function isPending(value: unknown): value is { reanalysis: Reanalysis | null } {
  return (
    isRecord(value) &&
    (value.reanalysis === null || value.reanalysis === undefined || isReanalysis(value.reanalysis))
  );
}

function isOutcome(value: unknown): value is Outcome {
  return isRecord(value) && isReanalysis(value.reanalysis) && isPortfolioRecord(value.portfolio);
}

export const loadPending = (id: string, signal: AbortSignal) =>
  call('GET', `${base(id)}/reanalyses/pending`, undefined, isPending, signal);

export const loadReanalysis = (id: string, reanalysisId: string, signal: AbortSignal) =>
  call(
    'GET',
    `${base(id)}/reanalyses/${encodeURIComponent(reanalysisId)}`,
    undefined,
    isReanalysis,
    signal,
  );

export const analyze = (
  id: string,
  period: { startDate: string; endDate: string },
  signal: AbortSignal,
) => call('POST', `${base(id)}/reanalyses`, period, isReanalysis, signal);

export const decide = (
  id: string,
  reanalysisId: string,
  body: { decision: 'APPROVE'; profile: string } | { decision: 'REJECT' },
  signal: AbortSignal,
) =>
  call(
    'POST',
    `${base(id)}/reanalyses/${encodeURIComponent(reanalysisId)}/decision`,
    body,
    isOutcome,
    signal,
  );
