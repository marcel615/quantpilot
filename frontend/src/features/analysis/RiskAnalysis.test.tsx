import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import { AnalysisConditions } from './AnalysisConditions';
import type { Confirmed } from './conditionsModel';
import { RiskAnalysis } from './RiskAnalysis';

const confirmed: Confirmed = {
  symbols: ['NVDA', 'SPY'],
  period: { startDate: '2023-01-02', endDate: '2025-12-31' },
  riskTarget: 'MAX_DRAWDOWN',
  weights: {
    mode: 'AUTO',
    minimumWeightPercent: 0,
    allocations: [
      { symbol: 'NVDA', weightPercent: 50 },
      { symbol: 'SPY', weightPercent: 50 },
    ],
  },
};

const report = {
  conditions: confirmed,
  dataPeriod: { startDate: '2023-01-03', endDate: '2025-12-31', tradingDays: 752, returnDays: 751 },
  portfolio: {
    cumulativeReturn: 0.4321,
    dailyVolatility: 0.012,
    annualizedVolatility: 0.2,
    maxDrawdown: { value: 0.1834, peakDate: '2024-07-10', troughDate: '2024-08-07' },
  },
  crashDays: {
    boundary: -0.0123,
    count: 75,
    averageReturn: -0.0201,
    worstReturn: -0.0712,
    worstDate: '2024-08-05',
  },
  coDecline: { days: 120, ratio: 0.16 },
  holdings: [
    {
      symbol: 'NVDA',
      weightPercent: 50,
      sector: 'Technology',
      cumulativeReturn: 1.2,
      annualizedVolatility: 0.5,
      maxDrawdown: 0.37,
      crashDayAverageReturn: -0.04,
      crashDayDeclineRatio: 0.9,
    },
    {
      symbol: 'SPY',
      weightPercent: 50,
      sector: 'Equity',
      cumulativeReturn: 0.3,
      annualizedVolatility: 0.16,
      maxDrawdown: 0.19,
      crashDayAverageReturn: null,
      crashDayDeclineRatio: null,
    },
  ],
  correlation: {
    symbols: ['NVDA', 'SPY'],
    matrix: [
      [1, 0.7],
      [0.7, null],
    ],
    averagePairwise: 0.7,
  },
  sectorConcentration: {
    sectors: [
      { sector: 'Technology', weightPercent: 50 },
      { sector: 'Equity', weightPercent: 50 },
    ],
    largestSector: { sector: 'Technology', weightPercent: 50 },
    herfindahlIndex: 0.5,
  },
};

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const run = () => screen.getByRole('button', { name: /위험 분석 실행|다시 분석/ });

it('sends the confirmed conditions with their weights as entered weights and shows the report', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(report));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());

  const section = screen.getByRole('region', { name: '포트폴리오 위험 분석' });
  expect(await within(section).findByText('43.21%')).toBeTruthy();
  const [url, request] = fetch.mock.calls[0];
  expect(url).toBe('/api/analysis/risk');
  expect(JSON.parse(request.body)).toEqual({
    symbols: ['NVDA', 'SPY'],
    period: confirmed.period,
    riskTarget: 'MAX_DRAWDOWN',
    weights: { mode: 'MANUAL', allocations: confirmed.weights.allocations },
  });
  const text = section.textContent ?? '';
  expect(text).toContain('18.34%');
  expect(text).toContain('2024-07-10 고점 → 2024-08-07 저점');
  expect(text).toContain('하락일 75일의 평균 수익률은 -2.01%');
  expect(text).toContain('2024-08-05의 -7.12%');
  expect(text).toContain('같은 날 하락한 거래일은 120일');
  expect(text).toContain('가장 큰 비중은 Technology 50%');
  const matrix = within(section).getByRole('table', { name: '종목 간 상관계수' });
  expect(within(matrix).getAllByRole('row')).toHaveLength(3);
  expect(within(matrix).getAllByText('—')).toHaveLength(1);
  expect(section.textContent).toContain('0.70');
});

it('explains a single holding and a portfolio without a crash day', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json({
        ...report,
        crashDays: {
          boundary: 0,
          count: 0,
          averageReturn: null,
          worstReturn: null,
          worstDate: null,
        },
        coDecline: null,
        correlation: {
          symbols: ['NVDA', 'SPY'],
          matrix: [
            [1, null],
            [null, 1],
          ],
          averagePairwise: null,
        },
      }),
    ),
  );
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());

  expect(await screen.findByText('하락한 거래일이 없어 급락일이 없습니다.')).toBeTruthy();
  expect(screen.getByText('종목이 하나라 동반 하락을 계산하지 않습니다.')).toBeTruthy();
  expect(screen.getByText(/수익률이 변하지 않은 종목이 있어/)).toBeTruthy();
});

it('shows a loading state, then lets the user analyse again', async () => {
  let release: (response: Response) => void = () => undefined;
  const fetch = vi
    .fn()
    .mockReturnValueOnce(new Promise<Response>((resolve) => (release = resolve)))
    .mockResolvedValue(Response.json(report));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());
  const button = screen.getByRole('button', { name: '분석 중…' });
  expect((button as HTMLButtonElement).disabled).toBe(true);
  await user.click(button);
  expect(fetch).toHaveBeenCalledTimes(1);

  release(Response.json(report));
  expect(await screen.findByText('43.21%')).toBeTruthy();
  await user.click(screen.getByRole('button', { name: '다시 분석' }));
  expect(fetch).toHaveBeenCalledTimes(2);
});

it('lists which symbols lack prices instead of showing a result', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json(
        {
          code: 'ANALYSIS_INSUFFICIENT_DATA',
          message: '분석에 필요한 가격 데이터가 부족합니다.',
          errors: [
            {
              field: 'symbols[1]',
              message: 'SPY: 2024-03-01 포함 2개 거래일의 가격이 없어 분석할 수 없습니다.',
            },
          ],
        },
        { status: 422 },
      ),
    ),
  );
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());

  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('가격 데이터가 부족해');
  expect(alert.textContent).toContain('SPY: 2024-03-01 포함 2개 거래일');
  expect(screen.queryByText('포트폴리오 요약')).toBeNull();
});

it.each([
  [
    Response.json(
      {
        code: 'ANALYSIS_DATA_SOURCE_UNAVAILABLE',
        message: '시세 공급원을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
        errors: [],
      },
      { status: 502 },
    ),
    '시세 공급원을 사용할 수 없습니다.',
  ],
  [new Response('<html>bad gateway</html>', { status: 502 }), '다시 시도하세요.'],
  [Response.json({ ...report, holdings: [] }), '다시 시도하세요.'],
])('reports a failed analysis (%#)', async (response, message) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response));
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());

  expect((await screen.findByRole('alert')).textContent).toContain(message);
  expect(screen.queryByText('포트폴리오 요약')).toBeNull();
});

it('reports a network failure and can retry', async () => {
  const fetch = vi
    .fn()
    .mockRejectedValueOnce(new TypeError('offline'))
    .mockResolvedValue(Response.json(report));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<RiskAnalysis confirmed={confirmed} />);

  await user.click(run());
  expect((await screen.findByRole('alert')).textContent).toContain('다시 시도하세요.');

  await user.click(screen.getByRole('button', { name: '다시 분석' }));
  expect(await screen.findByText('43.21%')).toBeTruthy();
});

it('ignores a report that arrives after the conditions are changed', async () => {
  const confirmation = Response.json(confirmed);
  let release: (response: Response) => void = () => undefined;
  const fetch = vi
    .fn()
    .mockResolvedValueOnce(confirmation)
    .mockReturnValueOnce(new Promise<Response>((resolve) => (release = resolve)));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={['NVDA', 'SPY']} />);
  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  await user.click(await screen.findByRole('button', { name: '위험 분석 실행' }));

  const minimum = screen.getByLabelText('종목별 최소 비중 (%, 선택)');
  await user.type(minimum, '1');
  release(Response.json(report));

  expect(screen.queryByRole('region', { name: '포트폴리오 위험 분석' })).toBeNull();
  expect(screen.queryByText('43.21%')).toBeNull();
  expect(fetch.mock.calls[1][1].signal.aborted).toBe(true);
});

it('is offered only for confirmed conditions', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json(confirmed)));
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={['NVDA', 'SPY']} />);
  expect(screen.queryByRole('button', { name: '위험 분석 실행' })).toBeNull();

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));

  expect(await screen.findByRole('button', { name: '위험 분석 실행' })).toBeTruthy();
});
