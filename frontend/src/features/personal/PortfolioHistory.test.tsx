import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import PortfolioHistory from './PortfolioHistory';
import { apiError, stubApi } from './testApi';

const plan = {
  id: 'p-1',
  kind: 'PLAN',
  name: '성장 계획',
  convertedPortfolioId: null,
  items: [
    { symbol: 'NVDA', targetWeightPercent: 50 },
    { symbol: 'SPY', targetWeightPercent: 50 },
  ],
};

const revision = (number: number, extra: Record<string, unknown> = {}) => ({
  number,
  reason: 'EDITED',
  memo: null,
  name: '성장 계획',
  previousName: null,
  createdAt: `2026-11-${10 + number}T01:00:00Z`,
  reanalysisId: null,
  current: false,
  first: false,
  items: plan.items,
  changes: [],
  ...extra,
});

const page = (
  revisions: unknown[],
  nextBefore: number | null = null,
  reanalyses: unknown[] = [],
) => ({
  portfolio: plan,
  revisions,
  reanalyses,
  nextBefore,
});

const metrics = (value: number) => ({
  cumulativeReturn: value,
  annualizedVolatility: 0.2,
  maxDrawdown: { value: 0.1 },
});

const followUp = {
  revision: 2,
  changedAt: '2026-11-12T01:00:00Z',
  until: null,
  report: {
    basis: 'WEIGHT',
    baseDate: '2026-11-11',
    endDate: '2026-12-10',
    endReason: 'LATEST',
    tradingDays: 2,
    returnDays: 1,
    kept: { positions: [{ symbol: 'NVDA', weightPercent: 60 }], metrics: metrics(0.01) },
    changed: { positions: [{ symbol: 'SPY', weightPercent: 100 }], metrics: metrics(0.03) },
    difference: {
      cumulativeReturnPoints: 2,
      annualizedVolatilityPoints: 0,
      maxDrawdownPoints: -1.5,
    },
    values: [
      { date: '2026-11-11', kept: 100, changed: 100 },
      { date: '2026-12-10', kept: 101, changed: 103 },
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

const inApp = (node: React.ReactNode) => render(<AuthProvider>{node}</AuthProvider>);

it('lists the saved states newest first with what changed and keeps the current state apart', async () => {
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(
        page([
          revision(2, {
            current: true,
            memo: 'SPY로 분산',
            changes: [
              {
                symbol: 'NVDA',
                before: { symbol: 'NVDA', targetWeightPercent: 60 },
                after: { symbol: 'NVDA', targetWeightPercent: 50 },
              },
              { symbol: 'AAPL', before: { symbol: 'AAPL', targetWeightPercent: 40 }, after: null },
              { symbol: 'SPY', before: null, after: { symbol: 'SPY', targetWeightPercent: 50 } },
            ],
          }),
          revision(1, { reason: 'CREATED', first: true }),
        ]),
      ),
  });
  inApp(<PortfolioHistory id="p-1" />);

  const list = await screen.findByRole('list', { name: '변경 이력' });
  const entries = within(list).getAllByRole('listitem', { name: '' });
  expect(entries[0].textContent).toContain('#2 · 직접 수정 (현재)');
  expect(entries[0].textContent).toContain('메모: SPY로 분산');
  expect(entries[0].textContent).toContain('NVDA 변경: 60% → 50%');
  expect(entries[0].textContent).toContain('AAPL 제외: 40% → 없음');
  expect(entries[0].textContent).toContain('SPY 추가: 없음 → 50%');
  expect(list.textContent).toContain('#1 · 처음 저장');
  expect(list.textContent).toContain('처음 저장한 구성입니다.');
  expect(screen.getByText(/성장 계획 · 현재 구성/)).toBeTruthy();
  // The first state has nothing before it to compare with.
  expect(screen.getAllByRole('button', { name: '변경 후 성과 보기' })).toHaveLength(1);
  expect(screen.getByRole('link', { name: '재분석' }).getAttribute('href')).toBe(
    '#/portfolios/reanalysis?id=p-1',
  );
});

it('loads older states on request and says so when that fails', async () => {
  let failing = true;
  stubApi({
    'GET /api/portfolios/p-1/history': () => Response.json(page([revision(3), revision(2)], 2)),
    'GET /api/portfolios/p-1/history?before=2': () =>
      failing
        ? new Response('', { status: 500 })
        : Response.json(page([revision(1, { reason: 'CREATED', first: true })])),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '이전 이력 더 보기' }));
  expect(await screen.findByText('이전 이력을 불러오지 못했습니다.')).toBeTruthy();
  failing = false;
  await user.click(screen.getByRole('button', { name: '이전 이력 더 보기' }));

  expect(await screen.findByText(/#1 · 처음 저장/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: '이전 이력 더 보기' })).toBeNull();
});

it('shows the comparison with the composition kept and the way the period ended', async () => {
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(page([revision(2, { current: true }), revision(1, { first: true })])),
    'GET /api/portfolios/p-1/revisions/2/follow-up': () => Response.json(followUp),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '변경 후 성과 보기' }));

  const table = await screen.findByRole('table', {
    name: '변경 전 구성 유지와 실제 변경 구성 비교',
  });
  expect(within(table).getByRole('row', { name: /누적 수익률/ }).textContent).toContain('1.00%');
  expect(within(table).getByRole('row', { name: /누적 수익률/ }).textContent).toContain('3.00%');
  expect(within(table).getByRole('row', { name: /누적 수익률/ }).textContent).toContain('+2.00%p');
  expect(within(table).getByRole('row', { name: /최대 낙폭/ }).textContent).toContain('-1.50%p');
  expect(screen.getByText(/지금까지 완료된 마지막 거래일까지/)).toBeTruthy();
  expect(screen.getByRole('img', { name: /실제 변경 구성 103\.00/ })).toBeTruthy();
  expect(screen.getByRole('note').textContent).toContain('보장하지 않습니다');
});

it('compares holdings by rates and shows the amounts without subtracting them', async () => {
  const quantity = {
    ...followUp,
    report: {
      ...followUp.report,
      basis: 'QUANTITY',
      netTrade: 2194.8,
      kept: { ...followUp.report.kept, baseValue: 5544, endValue: 4711.15, profitLoss: -832.85 },
      changed: {
        ...followUp.report.changed,
        baseValue: 7738.8,
        endValue: 7003.35,
        profitLoss: -735.45,
      },
    },
  };
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(page([revision(2, { current: true }), revision(1, { first: true })])),
    'GET /api/portfolios/p-1/revisions/2/follow-up': () => Response.json(quantity),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '변경 후 성과 보기' }));

  const row = await screen.findByRole('row', { name: /기간 말 평가금액/ });
  expect(row.textContent).toContain('$4,711.15');
  expect(row.textContent).toContain('$7,003.35');
  expect(row.textContent).toContain('—');
  expect(screen.getByText(/순 매매금액이 US\$2,194.80/)).toBeTruthy();
});

it('explains why a change cannot be compared instead of showing a number', async () => {
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(page([revision(2, { current: true }), revision(1, { first: true })])),
    'GET /api/portfolios/p-1/revisions/2/follow-up': () =>
      apiError(422, 'ANALYSIS_INSUFFICIENT_DATA', '변경 이후 비교할 거래일이 부족합니다.'),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '변경 후 성과 보기' }));

  expect((await screen.findByRole('alert')).textContent).toContain('21거래일 이상 지난 뒤');
  expect(screen.queryByRole('table', { name: /비교/ })).toBeNull();
});

it('retries a follow-up that failed for a reason the person cannot act on', async () => {
  let failing = true;
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(page([revision(2, { current: true }), revision(1, { first: true })])),
    'GET /api/portfolios/p-1/revisions/2/follow-up': () =>
      failing ? new Response('', { status: 500 }) : Response.json(followUp),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '변경 후 성과 보기' }));
  expect((await screen.findByRole('alert')).textContent).toContain('계산하지 못했습니다');
  failing = false;
  await user.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByRole('table', { name: /비교/ })).toBeTruthy();
});

it('opens the analysis behind a reanalysis approval as it was saved', async () => {
  const saved = {
    id: 'r-1',
    status: 'APPROVED',
    baseRevision: 1,
    periodStart: '2025-01-01',
    periodEnd: '2025-12-31',
    chosenProfile: 'BALANCED',
    createdAt: '2026-11-12T00:00:00Z',
    decidedAt: '2026-11-12T01:00:00Z',
    result: {
      recommendation: {
        status: 'OK',
        selectionPeriod: { startDate: '2025-01-02', endDate: '2025-10-01' },
        validationPeriod: { startDate: '2025-10-01', endDate: '2025-12-31' },
        selectionBase: { metrics: metrics(0.1) },
        validationBase: { metrics: metrics(0.05) },
        recommendations: [
          {
            profile: 'BALANCED',
            symbol: 'SPY',
            weightPercent: 15,
            selection: {
              metrics: metrics(0.12),
              versusBase: {
                cumulativeReturnPoints: 2,
                annualizedVolatilityPoints: -1,
                maxDrawdownPoints: -1,
              },
            },
            validation: null,
          },
        ],
      },
      current: [{ symbol: 'NVDA', currentPercent: 100, proposedPercent: 100 }],
      proposals: [
        {
          profile: 'BALANCED',
          symbol: 'SPY',
          weightPercent: 15,
          applicable: true,
          unavailableReason: null,
          weights: [
            { symbol: 'NVDA', currentPercent: 100, proposedPercent: 85 },
            { symbol: 'SPY', currentPercent: null, proposedPercent: 15 },
          ],
        },
      ],
    },
  };
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      Response.json(
        page(
          [revision(2, { current: true, reason: 'REANALYSIS', reanalysisId: 'r-1' }), revision(1)],
          null,
          [
            {
              id: 'r-1',
              status: 'APPROVED',
              periodStart: '2025-01-01',
              periodEnd: '2025-12-31',
              chosenProfile: 'BALANCED',
              createdAt: saved.createdAt,
              decidedAt: saved.decidedAt,
            },
          ],
        ),
      ),
    'GET /api/portfolios/p-1/reanalyses/r-1': () => Response.json(saved),
  });
  const user = userEvent.setup();
  inApp(<PortfolioHistory id="p-1" />);

  await user.click(await screen.findByRole('button', { name: '당시 재분석 결과 보기' }));

  const result = await screen.findByRole('region', { name: '재분석 결과' });
  expect(result.textContent).toContain('NVDA 85%, SPY 15%');
  expect(result.textContent).toContain('승인함 (균형형)');
  // A saved analysis offers no decision any more.
  expect(within(result).queryByRole('button', { name: /목표 변경/ })).toBeNull();
  expect(screen.getByText('재분석 기록')).toBeTruthy();
});

it('tells a missing or foreign portfolio apart from a failure and asks for sign-in', async () => {
  stubApi({
    'GET /api/portfolios/p-1/history': () =>
      apiError(404, 'PORTFOLIO_NOT_FOUND', '포트폴리오를 찾을 수 없습니다.'),
  });
  inApp(<PortfolioHistory id="p-1" />);
  expect((await screen.findByRole('alert')).textContent).toBe('포트폴리오를 찾을 수 없습니다.');
  cleanup();

  stubApi({ 'GET /api/auth/me': () => new Response('', { status: 401 }) });
  inApp(<PortfolioHistory id="p-1" />);
  expect(await screen.findByText('로그인하면 내 정보를 저장하고 볼 수 있습니다.')).toBeTruthy();
});
