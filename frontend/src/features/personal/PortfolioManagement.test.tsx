import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import PortfolioManagement from './PortfolioManagement';
import { apiError, stubApi } from './testApi';

const totals = {
  cost: 1000,
  pricedCost: 1000,
  marketValue: 1200,
  unrealizedPnl: 200,
  returnPercent: 20,
};
const concentration = {
  topSymbol: { symbol: 'NVDA', weightPercent: 75 },
  symbolHerfindahl: 0.625,
  topSector: { sector: 'Technology', weightPercent: 75 },
  sectorHerfindahl: 0.625,
};
const row = (symbol: string, marketValue: number | null, extra = {}) => ({
  symbol,
  sector: symbol === 'NVDA' ? 'Technology' : '미분류',
  quantity: 3,
  averagePrice: 100,
  cost: 300,
  price: marketValue === null ? null : marketValue / 3,
  priceDate: marketValue === null ? null : '2026-12-11',
  stalePrice: false,
  marketValue,
  unrealizedPnl: marketValue === null ? null : marketValue - 300,
  returnPercent: marketValue === null ? null : ((marketValue - 300) / 300) * 100,
  weightPercent: marketValue === null ? null : 75,
  ...extra,
});
const valuation = (unpriced: string[] = []) => ({
  totals,
  holdings: [row('NVDA', 900), row('SPY', unpriced.length ? null : 300, { stalePrice: true })],
  sectors: [{ sector: 'Technology', marketValue: 900, weightPercent: 75 }],
  concentration,
  unpriced,
});
const performance = (unpriced: string[] = []) => ({
  asOf: '2026-12-11',
  currency: 'USD',
  consolidated: valuation(unpriced),
  portfolios: [{ id: 'a-1', name: '연금 계좌', ...valuation(unpriced) }],
});

const metrics = (value: number) => ({
  cumulativeReturn: value,
  annualizedVolatility: 0.2,
  maxDrawdown: { value: 0.1, peakDate: '2025-03-03', troughDate: '2025-04-04' },
});
const difference = {
  cumulativeReturnPoints: 1,
  annualizedVolatilityPoints: -1,
  maxDrawdownPoints: -1,
};
const positions = [
  { symbol: 'NVDA', kind: 'ASSET', weightPercent: 70 },
  { symbol: 'BLNK', kind: 'ASSET', weightPercent: 30 },
];
const inclusion = {
  holdings: {
    asOf: '2026-12-11',
    marketValue: 1200,
    allocations: [
      { symbol: 'NVDA', weightPercent: 75 },
      { symbol: 'SPY', weightPercent: 25 },
    ],
  },
  comparison: {
    dataPeriod: {
      startDate: '2025-01-02',
      endDate: '2025-12-31',
      tradingDays: 250,
      returnDays: 249,
    },
    base: {
      positions: [{ symbol: 'NVDA', kind: 'ASSET', weightPercent: 100 }],
      metrics: metrics(0.1),
    },
    scenarios: [
      {
        name: '후보 편입',
        type: 'CANDIDATE',
        positions,
        metrics: metrics(0.15),
        versusBase: difference,
        matchedCash: { cashPercent: 30, positions, metrics: metrics(0.07), versusBase: difference },
        versusMatchedCash: difference,
      },
    ],
  },
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

const renderManagement = () =>
  render(
    <AuthProvider>
      <PortfolioManagement />
    </AuthProvider>,
  );

it('shows the consolidated and per-portfolio valuation with a stale price marked', async () => {
  stubApi({ 'GET /api/portfolios/performance': () => Response.json(performance()) });
  renderManagement();

  const table = await screen.findAllByRole('table', { name: '통합 보유 종목' });
  const nvda = within(table[0]).getByRole('row', { name: /NVDA/ });
  expect(nvda.textContent).toContain('$900.00');
  expect(nvda.textContent).toContain('+200.00%');
  expect(within(table[0]).getByRole('row', { name: /SPY/ }).textContent).toContain(
    '2026-12-11 종가',
  );
  expect(screen.getByText(/2026-12-11 종가\(가장 최근에 마감한 거래일\) 기준/)).toBeTruthy();
  expect(screen.getAllByText(/최대 비중 종목은 NVDA\(75.00%\)/)).toHaveLength(2);
  expect(screen.getByRole('table', { name: '연금 계좌 보유 종목' })).toBeTruthy();
});

it('names the holdings without a price and does not offer the inclusion comparison', async () => {
  stubApi({ 'GET /api/portfolios/performance': () => Response.json(performance(['SPY'])) });
  renderManagement();

  expect(
    (await screen.findAllByText(/가격 데이터를 찾지 못한 종목\(SPY\)/)).length,
  ).toBeGreaterThan(0);
  expect(screen.getByText(/편입 전후 비교를 할 수 없습니다/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: '편입 전후 비교' })).toBeNull();
});

it('shows the empty state without actual holdings', async () => {
  stubApi({
    'GET /api/portfolios/performance': () =>
      Response.json({ asOf: null, currency: 'USD', consolidated: null, portfolios: [] }),
  });
  renderManagement();

  expect(await screen.findByText('평가할 실제 투자가 없습니다')).toBeTruthy();
  expect(screen.getByRole('link', { name: '보유 자산 등록' }).getAttribute('href')).toBe(
    '#/portfolios/holdings',
  );
});

it('explains a failed valuation and tries again', async () => {
  let failing = true;
  stubApi({
    'GET /api/portfolios/performance': () =>
      failing
        ? apiError(
            503,
            'ANALYSIS_UNAVAILABLE',
            '분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
          )
        : Response.json(performance()),
  });
  const user = userEvent.setup();
  renderManagement();

  expect((await screen.findByRole('alert')).textContent).toContain(
    '분석 서비스를 사용할 수 없습니다',
  );
  failing = false;
  await user.click(screen.getByRole('button', { name: '다시 시도' }));
  expect(await screen.findAllByRole('table', { name: '통합 보유 종목' })).toBeTruthy();
});

it('compares the account with candidates and shows the result', async () => {
  const api = stubApi({
    'GET /api/portfolios/performance': () => Response.json(performance()),
    'POST /api/portfolios/inclusion-comparison': () => Response.json(inclusion),
  });
  const user = userEvent.setup();
  renderManagement();

  await user.click(await screen.findByRole('button', { name: '편입 전후 비교' }));
  expect(api.sent('POST /api/portfolios/inclusion-comparison')).toHaveLength(0);
  expect(screen.getAllByRole('alert').length).toBeGreaterThan(0);

  await user.type(screen.getByLabelText('종목 티커'), 'blnk');
  await user.type(screen.getByLabelText('편입 비중(%)'), '30');
  await user.click(screen.getByRole('button', { name: '편입 전후 비교' }));

  expect(await screen.findByRole('table', { name: '조합별 성과 비교' })).toBeTruthy();
  expect(screen.getByText(/NVDA 75%, SPY 25%/)).toBeTruthy();
  const [sent] = api.sent('POST /api/portfolios/inclusion-comparison') as Array<{
    candidates: unknown;
    period: { startDate: string; endDate: string };
  }>;
  expect(sent.candidates).toEqual([{ symbol: 'BLNK', weightPercent: 30 }]);
  expect(sent.period.startDate < sent.period.endDate).toBe(true);
});

it('shows the server refusal of a candidate under its input', async () => {
  stubApi({
    'GET /api/portfolios/performance': () => Response.json(performance()),
    'POST /api/portfolios/inclusion-comparison': () =>
      apiError(400, 'ANALYSIS_INVALID_CONDITIONS', '입력값을 확인해 주세요.', [
        { field: 'candidates[0].symbol', message: '이미 보유한 종목입니다.' },
      ]),
  });
  const user = userEvent.setup();
  renderManagement();

  await user.type(await screen.findByLabelText('종목 티커'), 'NVDA');
  await user.type(screen.getByLabelText('편입 비중(%)'), '10');
  await user.click(screen.getByRole('button', { name: '편입 전후 비교' }));

  expect(await screen.findByText('이미 보유한 종목입니다.')).toBeTruthy();
  expect(screen.queryByRole('table', { name: '조합별 성과 비교' })).toBeNull();
});

it('treats an incomplete comparison answer as a failure', async () => {
  stubApi({
    'GET /api/portfolios/performance': () => Response.json(performance()),
    'POST /api/portfolios/inclusion-comparison': () =>
      Response.json({ ...inclusion, comparison: { ...inclusion.comparison, scenarios: [] } }),
  });
  const user = userEvent.setup();
  renderManagement();

  await user.type(await screen.findByLabelText('종목 티커'), 'BLNK');
  await user.type(screen.getByLabelText('편입 비중(%)'), '10');
  await user.click(screen.getByRole('button', { name: '편입 전후 비교' }));

  expect(await screen.findByText('비교하지 못했습니다. 잠시 후 다시 시도해 주세요.')).toBeTruthy();
});
