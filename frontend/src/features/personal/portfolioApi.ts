import { isArrayOf, isFiniteNumber, isRecord, isString } from '../../shared/json';
import { isDataPeriod, isPortfolio, isScenarioResult } from '../analysis/comparisonApi';
import type { ComparisonReport } from '../analysis/comparisonModel';
import { call, callForNothing } from './client';

export type PortfolioKind = 'PLAN' | 'ACTUAL';
export type PortfolioItem = {
  symbol: string;
  targetWeightPercent?: number;
  quantity?: number;
  averagePrice?: number;
};
export type Portfolio = {
  id: string;
  kind: PortfolioKind;
  name: string;
  convertedPortfolioId: string | null;
  items: PortfolioItem[];
};

function isItem(value: unknown): value is PortfolioItem {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    [value.targetWeightPercent, value.quantity, value.averagePrice].every(
      (field) => field === undefined || isFiniteNumber(field),
    )
  );
}

export function isPortfolioRecord(value: unknown): value is Portfolio {
  return (
    isRecord(value) &&
    isString(value.id) &&
    (value.kind === 'PLAN' || value.kind === 'ACTUAL') &&
    isString(value.name) &&
    (value.convertedPortfolioId === null || isString(value.convertedPortfolioId)) &&
    isArrayOf(value.items, isItem)
  );
}

function isPortfolioList(value: unknown): value is { portfolios: Portfolio[] } {
  return isRecord(value) && isArrayOf(value.portfolios, isPortfolioRecord);
}

// What a form sends: numbers are already parsed from the text the user typed.
export type ItemInput = {
  symbol: string;
  targetWeightPercent?: number;
  quantity?: number;
  averagePrice?: number;
};

export const listPortfolios = (signal: AbortSignal) =>
  call('GET', '/api/portfolios', undefined, isPortfolioList, signal);

export const getPortfolio = (id: string, signal: AbortSignal) =>
  call('GET', '/api/portfolios/' + encodeURIComponent(id), undefined, isPortfolioRecord, signal);

export const createPortfolio = (
  body: { kind: PortfolioKind; name: string; items: ItemInput[] },
  signal: AbortSignal,
) => call('POST', '/api/portfolios', body, isPortfolioRecord, signal);

// `reason` and `memo` describe the change in the history of the portfolio (a reason applies to actual holdings).
export const updatePortfolio = (
  id: string,
  body: { name: string; items: ItemInput[]; reason?: string; memo?: string },
  signal: AbortSignal,
) => call('PUT', '/api/portfolios/' + encodeURIComponent(id), body, isPortfolioRecord, signal);

export const deletePortfolio = (id: string, signal: AbortSignal) =>
  callForNothing('DELETE', '/api/portfolios/' + encodeURIComponent(id), signal);

export const convertPlan = (
  id: string,
  body: { name?: string; holdings: ItemInput[] },
  signal: AbortSignal,
) =>
  call(
    'POST',
    '/api/portfolios/' + encodeURIComponent(id) + '/conversion',
    body,
    isPortfolioRecord,
    signal,
  );

// ----- performance of the actual holdings -----

type Nullable<T> = T | null;
export type Totals = {
  cost: number;
  pricedCost: number;
  marketValue: number;
  unrealizedPnl: number;
  returnPercent: Nullable<number>;
};
export type HoldingRow = {
  symbol: string;
  sector: string;
  quantity: number;
  averagePrice: number;
  cost: number;
  price: Nullable<number>;
  priceDate: Nullable<string>;
  stalePrice: boolean;
  marketValue: Nullable<number>;
  unrealizedPnl: Nullable<number>;
  returnPercent: Nullable<number>;
  weightPercent: Nullable<number>;
};
export type SectorRow = { sector: string; marketValue: number; weightPercent: Nullable<number> };
export type Concentration = {
  topSymbol: Nullable<{ symbol: string; weightPercent: Nullable<number> }>;
  symbolHerfindahl: Nullable<number>;
  topSector: Nullable<{ sector: string; weightPercent: Nullable<number> }>;
  sectorHerfindahl: Nullable<number>;
};
export type Valuation = {
  totals: Totals;
  holdings: HoldingRow[];
  sectors: SectorRow[];
  concentration: Concentration;
  unpriced: string[];
};
export type PortfolioValuation = Valuation & { id: string; name: string };
export type Performance = {
  asOf: Nullable<string>;
  currency: string;
  consolidated: Nullable<Valuation>;
  portfolios: PortfolioValuation[];
};

const isNumberOrNull = (value: unknown): value is number | null =>
  value === null || isFiniteNumber(value);
const isStringOrNull = (value: unknown): value is string | null =>
  value === null || isString(value);

function isTotals(value: unknown): value is Totals {
  return (
    isRecord(value) &&
    isFiniteNumber(value.cost) &&
    isFiniteNumber(value.pricedCost) &&
    isFiniteNumber(value.marketValue) &&
    isFiniteNumber(value.unrealizedPnl) &&
    isNumberOrNull(value.returnPercent)
  );
}

function isHoldingRow(value: unknown): value is HoldingRow {
  return (
    isRecord(value) &&
    isString(value.symbol) &&
    isString(value.sector) &&
    isFiniteNumber(value.quantity) &&
    isFiniteNumber(value.averagePrice) &&
    isFiniteNumber(value.cost) &&
    isNumberOrNull(value.price) &&
    isStringOrNull(value.priceDate) &&
    typeof value.stalePrice === 'boolean' &&
    isNumberOrNull(value.marketValue) &&
    isNumberOrNull(value.unrealizedPnl) &&
    isNumberOrNull(value.returnPercent) &&
    isNumberOrNull(value.weightPercent)
  );
}

function isSectorRow(value: unknown): value is SectorRow {
  return (
    isRecord(value) &&
    isString(value.sector) &&
    isFiniteNumber(value.marketValue) &&
    isNumberOrNull(value.weightPercent)
  );
}

function isConcentration(value: unknown): value is Concentration {
  if (!isRecord(value)) return false;
  const { topSymbol, topSector } = value;
  return (
    (topSymbol === null ||
      (isRecord(topSymbol) &&
        isString(topSymbol.symbol) &&
        isNumberOrNull(topSymbol.weightPercent))) &&
    (topSector === null ||
      (isRecord(topSector) &&
        isString(topSector.sector) &&
        isNumberOrNull(topSector.weightPercent))) &&
    isNumberOrNull(value.symbolHerfindahl) &&
    isNumberOrNull(value.sectorHerfindahl)
  );
}

function isValuation(value: unknown): value is Valuation {
  return (
    isRecord(value) &&
    isTotals(value.totals) &&
    isArrayOf(value.holdings, isHoldingRow) &&
    isArrayOf(value.sectors, isSectorRow) &&
    isConcentration(value.concentration) &&
    isArrayOf(value.unpriced, isString)
  );
}

function isPortfolioValuation(value: unknown): value is PortfolioValuation {
  return isRecord(value) && isString(value.id) && isString(value.name) && isValuation(value);
}

export function isPerformance(value: unknown): value is Performance {
  return (
    isRecord(value) &&
    isStringOrNull(value.asOf) &&
    isString(value.currency) &&
    (value.consolidated === undefined ||
      value.consolidated === null ||
      isValuation(value.consolidated)) &&
    isArrayOf(value.portfolios, isPortfolioValuation)
  );
}

export const loadPerformance = (signal: AbortSignal) =>
  call('GET', '/api/portfolios/performance', undefined, isPerformance, signal);

// ----- comparison of the whole account before and after adding candidates -----

export type InclusionComparison = {
  holdings: {
    asOf: string;
    marketValue: number;
    allocations: { symbol: string; weightPercent: number }[];
  };
  comparison: ComparisonReport;
};

export const INCLUSION_SCENARIO_NAME = '후보 편입';

function isAllocation(value: unknown): value is { symbol: string; weightPercent: number } {
  return isRecord(value) && isString(value.symbol) && isFiniteNumber(value.weightPercent);
}

export function isInclusionComparison(value: unknown): value is InclusionComparison {
  if (!isRecord(value) || !isRecord(value.holdings) || !isRecord(value.comparison)) return false;
  const { holdings, comparison } = value;
  return (
    isString(holdings.asOf) &&
    isFiniteNumber(holdings.marketValue) &&
    isArrayOf(holdings.allocations, isAllocation) &&
    isDataPeriod(comparison.dataPeriod) &&
    isRecord(comparison.base) &&
    isPortfolio(comparison.base) &&
    Array.isArray(comparison.scenarios) &&
    comparison.scenarios.length === 1 &&
    isScenarioResult(comparison.scenarios[0], { name: INCLUSION_SCENARIO_NAME, type: 'CANDIDATE' })
  );
}

export const compareInclusion = (
  body: {
    period: { startDate: string; endDate: string };
    candidates: { symbol: string; weightPercent: number }[];
  },
  signal: AbortSignal,
) => call('POST', '/api/portfolios/inclusion-comparison', body, isInclusionComparison, signal);
