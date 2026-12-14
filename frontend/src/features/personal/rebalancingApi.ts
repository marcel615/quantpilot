import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import { call } from './client';

export const scenarioNames = {
  TRADE: '기존 자산 매매',
  BUY_ONLY: '신규 투자금만 활용',
  MIXED: '신규 투자금과 기존 자산 매매',
  WITHDRAW: '현금 확보',
};

type Row = {
  symbol: string;
  targetWeightPercent: number;
  currentWeightPercent: number | null;
  afterWeightPercent: number | null;
  buyAmount: number;
  sellAmount: number;
  realizedPnl: number;
};

type Scenario = {
  mode: keyof typeof scenarioNames;
  targetReached: boolean;
  additionalContribution: number | null;
  cashRaised: number;
  cashShortfall: number;
  rows: Row[];
};

type Report = {
  asOf: string;
  currency: 'USD';
  staleSymbols: string[];
  scenarios: Scenario[];
};

type Tolerances = Record<string, number>;
type Ranges = { tolerances: Tolerances };
type Alert = {
  actualId: string;
  actualName: string;
  planName: string;
  symbol: string;
  currentWeight: number;
  targetWeight: number;
  lower: number;
  upper: number;
};
type Alerts = { asOf: string | null; unavailablePortfolios: string[]; notices: Alert[] };

function isNullableNumber(value: unknown): value is number | null {
  return value === null || isFiniteNumber(value);
}

function isRow(value: unknown): value is Row {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    isFiniteNumber(value.targetWeightPercent) &&
    isNullableNumber(value.currentWeightPercent) &&
    isNullableNumber(value.afterWeightPercent) &&
    isFiniteNumber(value.buyAmount) &&
    isFiniteNumber(value.sellAmount) &&
    isFiniteNumber(value.realizedPnl)
  );
}

function isScenario(value: unknown): value is Scenario {
  return (
    isRecord(value) &&
    isString(value.mode) &&
    Object.hasOwn(scenarioNames, value.mode) &&
    typeof value.targetReached === 'boolean' &&
    isNullableNumber(value.additionalContribution) &&
    isFiniteNumber(value.cashRaised) &&
    isFiniteNumber(value.cashShortfall) &&
    isArrayOf(value.rows, isRow)
  );
}

function isReport(value: unknown): value is Report {
  return (
    isRecord(value) &&
    isString(value.asOf) &&
    value.currency === 'USD' &&
    isArrayOf(value.staleSymbols, isString) &&
    isArrayOf(value.scenarios, isScenario) &&
    new Set(value.scenarios.map((scenario) => scenario.mode)).size === 4 &&
    value.scenarios.length === 4
  );
}

function isRanges(value: unknown): value is Ranges {
  return (
    isRecord(value) &&
    isRecord(value.tolerances) &&
    Object.values(value.tolerances).every(isFiniteNumber)
  );
}

function isAlert(value: unknown): value is Alert {
  return (
    isRecord(value) &&
    isString(value.actualId) &&
    isString(value.actualName) &&
    isString(value.planName) &&
    isString(value.symbol) &&
    isFiniteNumber(value.currentWeight) &&
    isFiniteNumber(value.targetWeight) &&
    isFiniteNumber(value.lower) &&
    isFiniteNumber(value.upper)
  );
}

function isAlerts(value: unknown): value is Alerts {
  return (
    isRecord(value) &&
    (value.asOf === null || isString(value.asOf)) &&
    isArrayOf(value.unavailablePortfolios, isString) &&
    isArrayOf(value.notices, isAlert)
  );
}

const base = '/api/portfolios/rebalancing';

function pairPath(actualId: string, planId: string) {
  return `${base}/${encodeURIComponent(actualId)}/${encodeURIComponent(planId)}`;
}

export const compareRebalancing = (
  actualId: string,
  planId: string,
  amounts: { contribution: number; withdrawal: number },
  signal: AbortSignal,
) => call('POST', pairPath(actualId, planId), amounts, isReport, signal);

export const readRanges = (actualId: string, planId: string, signal: AbortSignal) =>
  call('GET', pairPath(actualId, planId) + '/ranges', undefined, isRanges, signal);

export const saveRanges = (
  actualId: string,
  planId: string,
  tolerances: Tolerances,
  signal: AbortSignal,
) => call('PUT', pairPath(actualId, planId) + '/ranges', { tolerances }, isRanges, signal);

export const readDriftAlerts = (signal: AbortSignal) =>
  call('GET', base + '/alerts', undefined, isAlerts, signal);

export type { Report, Tolerances };
