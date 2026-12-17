import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import Reanalysis from './Reanalysis';
import { apiError, stubApi } from './testApi';

const plan = {
  id: 'p-1',
  kind: 'PLAN',
  name: '성장 계획',
  convertedPortfolioId: null,
  items: [
    { symbol: 'NVDA', targetWeightPercent: 60 },
    { symbol: 'AAPL', targetWeightPercent: 40 },
  ],
};

const metrics = (value: number) => ({
  cumulativeReturn: value,
  annualizedVolatility: 0.2,
  maxDrawdown: { value: 0.1 },
});
const candidate = (profile: string, symbol: string, weight: number) => ({
  profile,
  symbol,
  weightPercent: weight,
  selection: {
    metrics: metrics(0.12),
    versusBase: {
      cumulativeReturnPoints: 2,
      annualizedVolatilityPoints: -1,
      maxDrawdownPoints: -1.25,
    },
  },
  validation: null,
});
const proposal = (profile: string, weight: number, applicable = true) => ({
  profile,
  symbol: 'SPY',
  weightPercent: weight,
  applicable,
  unavailableReason: applicable ? null : '추천 종목이 이미 투자 계획에 있습니다.',
  weights: applicable
    ? [
        { symbol: 'NVDA', currentPercent: 60, proposedPercent: 60 * ((100 - weight) / 100) },
        { symbol: 'AAPL', currentPercent: 40, proposedPercent: 40 * ((100 - weight) / 100) },
        { symbol: 'SPY', currentPercent: null, proposedPercent: weight },
      ]
    : [],
});

const analysis = (status = 'PENDING', extra: Record<string, unknown> = {}) => ({
  id: 'r-1',
  status,
  baseRevision: 1,
  periodStart: '2023-12-17',
  periodEnd: '2026-12-17',
  chosenProfile: null,
  createdAt: '2026-12-17T00:00:00Z',
  decidedAt: null,
  result: {
    recommendation: {
      status: 'OK',
      selectionPeriod: { startDate: '2023-12-18', endDate: '2025-06-01' },
      validationPeriod: { startDate: '2025-06-01', endDate: '2026-12-16' },
      selectionBase: { metrics: metrics(0.1) },
      validationBase: { metrics: metrics(0.05) },
      recommendations: [
        candidate('RETURN', 'SPY', 10),
        candidate('BALANCED', 'SPY', 15),
        candidate('STABILITY', 'SPY', 20),
      ],
    },
    current: [
      { symbol: 'NVDA', currentPercent: 60, proposedPercent: 60 },
      { symbol: 'AAPL', currentPercent: 40, proposedPercent: 40 },
    ],
    proposals: [proposal('RETURN', 10), proposal('BALANCED', 15), proposal('STABILITY', 20)],
  },
  ...extra,
});

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

const inApp = (node: React.ReactNode) => render(<AuthProvider>{node}</AuthProvider>);
const listing = { 'GET /api/portfolios': () => Response.json({ portfolios: [plan] }) };

it('asks for an investment plan when there is none to reanalyze', async () => {
  stubApi({ 'GET /api/portfolios': () => Response.json({ portfolios: [] }) });
  inApp(<Reanalysis id={null} />);

  expect(await screen.findByText(/재분석할 투자 계획이 없습니다/)).toBeTruthy();
  expect(screen.getByRole('link', { name: '투자 계획 저장' }).getAttribute('href')).toBe(
    '#/portfolios/plan',
  );
});

it('analyzes the plan, shows the proposals and keeps the targets until one is approved', async () => {
  const api = stubApi({
    ...listing,
    'GET /api/portfolios/p-1/reanalyses/pending': () => Response.json({ reanalysis: null }),
    'POST /api/portfolios/p-1/reanalyses': () => Response.json(analysis(), { status: 201 }),
    'POST /api/portfolios/p-1/reanalyses/r-1/decision': () =>
      Response.json({
        reanalysis: analysis('APPROVED', { chosenProfile: 'BALANCED' }),
        portfolio: plan,
      }),
  });
  const user = userEvent.setup();
  inApp(<Reanalysis id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '재분석 실행' }));

  const table = await screen.findByRole('table', { name: '추천안별 목표 비중 비교' });
  expect(within(table).getByRole('row', { name: /균형형/ }).textContent).toContain(
    'NVDA 51%, AAPL 34%, SPY 15%',
  );
  expect(within(table).getByRole('row', { name: /균형형/ }).textContent).toContain('+2.00%p');
  expect(within(table).getByRole('row', { name: /균형형/ }).textContent).toContain('-1.25%p');
  expect(screen.getByText(/승인하기 전에는 목표 비중이 바뀌지 않고/)).toBeTruthy();
  expect(api.sent('POST /api/portfolios/p-1/reanalyses/r-1/decision')).toHaveLength(0);
  expect(api.sent('POST /api/portfolios/p-1/reanalyses')[0]).toEqual({
    startDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    endDate: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
  });

  await user.click(screen.getByRole('button', { name: '균형형 추천으로 목표 변경' }));

  expect(await screen.findByText(/균형형 추천을 승인해 목표 비중을 바꿨습니다/)).toBeTruthy();
  expect(api.sent('POST /api/portfolios/p-1/reanalyses/r-1/decision')[0]).toEqual({
    decision: 'APPROVE',
    profile: 'BALANCED',
  });
  expect(screen.queryByRole('table', { name: '추천안별 목표 비중 비교' })).toBeNull();
});

it('keeps the targets when the person declines and when no proposal applies', async () => {
  const api = stubApi({
    ...listing,
    'GET /api/portfolios/p-1/reanalyses/pending': () =>
      Response.json({
        reanalysis: analysis('PENDING', {
          result: {
            ...analysis().result,
            proposals: [
              proposal('RETURN', 10, false),
              proposal('BALANCED', 15),
              proposal('STABILITY', 20),
            ],
          },
        }),
      }),
    'POST /api/portfolios/p-1/reanalyses/r-1/decision': () =>
      Response.json({ reanalysis: analysis('REJECTED'), portfolio: plan }),
  });
  const user = userEvent.setup();
  inApp(<Reanalysis id="p-1" />);

  // An undecided analysis from an earlier visit is still there, and what cannot be applied says why.
  expect(
    await screen.findByText(/적용할 수 없음: 추천 종목이 이미 투자 계획에 있습니다/),
  ).toBeTruthy();
  expect(
    (screen.getByRole('button', { name: '수익 추구형 추천으로 목표 변경' }) as HTMLButtonElement)
      .disabled,
  ).toBe(true);

  await user.click(screen.getByRole('button', { name: '변경하지 않고 유지' }));

  expect(await screen.findByText('목표 비중을 바꾸지 않고 그대로 유지했습니다.')).toBeTruthy();
  expect(api.sent('POST /api/portfolios/p-1/reanalyses/r-1/decision')[0]).toEqual({
    decision: 'REJECT',
  });
});

it('explains an analysis without a recommendation and one the service refused', async () => {
  let answer = () =>
    Response.json(
      analysis('PENDING', {
        result: {
          ...analysis().result,
          recommendation: {
            ...analysis().result.recommendation,
            status: 'NO_MATCH',
            recommendations: [],
          },
          proposals: [],
        },
      }),
    );
  stubApi({
    ...listing,
    'GET /api/portfolios/p-1/reanalyses/pending': () => Response.json({ reanalysis: null }),
    'POST /api/portfolios/p-1/reanalyses': () => answer(),
  });
  const user = userEvent.setup();
  inApp(<Reanalysis id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '재분석 실행' }));
  expect(await screen.findByText(/조건을 만족하는 추천 자산이 없어/)).toBeTruthy();
  expect(screen.getByRole('button', { name: /확인했습니다/ })).toBeTruthy();

  answer = () =>
    apiError(502, 'ANALYSIS_DATA_SOURCE_UNAVAILABLE', '시장 데이터를 불러오지 못했습니다.');
  await user.click(screen.getByRole('button', { name: '재분석 실행' }));
  expect((await screen.findByRole('alert')).textContent).toBe('시장 데이터를 불러오지 못했습니다.');
});

it('says that the plan changed since the analysis instead of applying it', async () => {
  stubApi({
    ...listing,
    'GET /api/portfolios/p-1/reanalyses/pending': () => Response.json({ reanalysis: analysis() }),
    'POST /api/portfolios/p-1/reanalyses/r-1/decision': () =>
      apiError(
        409,
        'PORTFOLIO_CHANGED_SINCE_ANALYSIS',
        '재분석한 뒤 투자 계획이 바뀌었습니다. 현재 계획으로 다시 재분석해 주세요.',
      ),
  });
  const user = userEvent.setup();
  inApp(<Reanalysis id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '균형형 추천으로 목표 변경' }));

  expect((await screen.findByRole('alert')).textContent).toContain('투자 계획이 바뀌었습니다');
  expect(screen.getByRole('table', { name: '추천안별 목표 비중 비교' })).toBeTruthy();
});
