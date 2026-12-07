import type { Confirmed } from './conditionsModel';

export type Drawdown = { value: number; peakDate: string | null; troughDate: string | null };
export type HoldingRisk = {
  symbol: string;
  weightPercent: number;
  sector: string;
  cumulativeReturn: number;
  annualizedVolatility: number;
  maxDrawdown: number;
  crashDayAverageReturn: number | null;
  crashDayDeclineRatio: number | null;
};
export type SectorWeight = { sector: string; weightPercent: number };

// What `POST /api/analysis/risk` answers; ratios are fractions (0.1 is 10%), weights are percents.
export type RiskReport = {
  dataPeriod: { startDate: string; endDate: string; tradingDays: number; returnDays: number };
  portfolio: {
    cumulativeReturn: number;
    annualizedVolatility: number;
    maxDrawdown: Drawdown;
  };
  crashDays: {
    boundary: number;
    count: number;
    averageReturn: number | null;
    worstReturn: number | null;
    worstDate: string | null;
  };
  coDecline: { days: number; ratio: number } | null;
  holdings: HoldingRisk[];
  correlation: {
    symbols: string[];
    matrix: Array<Array<number | null>>;
    averagePairwise: number | null;
  };
  sectorConcentration: {
    sectors: SectorWeight[];
    largestSector: SectorWeight;
    herfindahlIndex: number;
  };
};

// The risk request repeats the confirmed weights as entered weights, so the analysis uses exactly what was confirmed.
export function riskRequestBody(confirmed: Confirmed): string {
  return JSON.stringify({
    symbols: confirmed.symbols,
    period: confirmed.period,
    riskTarget: confirmed.riskTarget,
    weights: { mode: 'MANUAL', allocations: confirmed.weights.allocations },
  });
}
