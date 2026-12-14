import { act, cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';
import type { Confirmed } from './conditionsModel';
import { Recommendations } from './Recommendations';
import { AnalysisConditions } from './AnalysisConditions';

const conditions: Confirmed = {
  symbols: ['NVDA'],
  period: { startDate: '2022-01-03', endDate: '2025-12-31' },
  riskTarget: 'MAX_DRAWDOWN',
  weights: {
    mode: 'AUTO',
    minimumWeightPercent: 30,
    allocations: [{ symbol: 'NVDA', weightPercent: 100 }],
  },
};
const metrics = {
  cumulativeReturn: 0.24,
  annualizedVolatility: 0.16,
  maxDrawdown: { value: 0.11, peakDate: null, troughDate: null },
};
const asset = (symbol: string, weightPercent: number) => ({ kind: 'ASSET', symbol, weightPercent });
const base = { metrics, positions: [asset('NVDA', 100)] };
const difference = {
  cumulativeReturnPoints: 2,
  annualizedVolatilityPoints: 0,
  maxDrawdownPoints: -1,
};
const scenario = (symbol: string) => ({
  name: symbol,
  type: 'CANDIDATE',
  positions: [asset('NVDA', 90), asset(symbol, 10)],
  metrics: { ...metrics, cumulativeReturn: 0.26 },
  versusBase: difference,
  matchedCash: {
    cashPercent: 10,
    positions: [asset('NVDA', 90), { kind: 'CASH', symbol: null, weightPercent: 10 }],
    metrics,
    versusBase: { ...difference, cumulativeReturnPoints: 0 },
  },
  versusMatchedCash: difference,
});
const report = {
  conditions,
  status: 'OK',
  selectionPeriod: {
    startDate: '2022-01-03',
    endDate: '2025-03-14',
    tradingDays: 802,
    returnDays: 801,
  },
  validationPeriod: {
    startDate: '2025-03-14',
    endDate: '2025-12-31',
    tradingDays: 201,
    returnDays: 200,
  },
  selectionBase: base,
  validationBase: base,
  pools: [
    { size: 35, available: 33, qualified: 2 },
    { size: 50, available: 46, qualified: 3 },
  ],
  recommendations: ['RETURN', 'BALANCED', 'STABILITY'].map((profile, index) => {
    const symbol = ['GLD', 'TLT', 'IEF'][index];
    return {
      profile,
      symbol,
      weightPercent: 10,
      returnRank: index + 1,
      drawdownRank: 3 - index,
      selection: scenario(symbol),
      validation: index === 2 ? null : scenario(symbol),
      longTerm: [
        { years: 3, cumulativeReturn: 0.152, maxDrawdown: 0.07 },
        { years: 5, cumulativeReturn: null, maxDrawdown: null },
      ],
    };
  }),
};
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
const run = () => screen.getByRole('button', { name: '추천 조합 계산' });
it('자동 최소 비중 조건을 전달하고 세 성향의 순위, 편입 효과와 사후 검증 결과를 비교한다', async () => {
  const user = userEvent.setup();
  const fetch = vi.fn().mockResolvedValue(Response.json(report));
  vi.stubGlobal('fetch', fetch);
  render(<Recommendations confirmed={conditions} />);
  await user.click(run());
  const cards = await screen.findAllByRole('article');
  expect(cards).toHaveLength(3);
  expect(fetch.mock.calls[0][0]).toBe('/api/analysis/recommendations');
  expect(JSON.parse(fetch.mock.calls[0][1].body)).toEqual({
    ...conditions,
    weights: { mode: 'AUTO', minimumWeightPercent: 30 },
  });
  const card = within(screen.getByRole('article', { name: '균형형' }));
  expect(card.getByText('TLT 10%')).toBeTruthy();
  expect(card.getByText(/수익률 2위 · 낙폭 감소 2위/)).toBeTruthy();
  await user.click(card.getByRole('button'));
  // The selected composition (cash is not a symbol of a plan) can be saved as an investment plan.
  const save = screen.getByRole('link', { name: '이 조합을 투자 계획으로 저장' });
  expect(decodeURIComponent(save.getAttribute('href') ?? '')).toBe(
    '#/portfolios/plan?name=균형형 TLT 10%&item=NVDA:90&item=TLT:10',
  );
  expect(screen.getAllByRole('table', { name: '조합별 성과 비교' })).toHaveLength(2);
  expect(screen.getByText(/3년 · 누적 수익률 15.20%/)).toBeTruthy();
  expect(screen.getByText('5년 · 데이터 부족')).toBeTruthy();
  await user.click(screen.getByRole('button', { name: '안정 추구형 선택' }));
  expect(screen.getByText(/검증 기간의 가격 데이터가 부족/)).toBeTruthy();
  expect(screen.getByRole('table', { name: '조합별 성과 비교' }).textContent).toContain(
    'NVDA 90%, IEF 10%',
  );
});
it.each([
  ['NO_MATCH', /적합한 후보가 없습니다/],
  ['INSUFFICIENT_DATA', /후보 ETF의 가격 데이터가 부족/],
] as const)('%s 상태를 구분하고 직접 비중으로 재시도할 수 있다', async (status, message) => {
  const user = userEvent.setup();
  const manual: Confirmed = {
    ...conditions,
    weights: { mode: 'MANUAL', allocations: conditions.weights.allocations },
  };
  const fetch = vi
    .fn()
    .mockResolvedValueOnce(new Response(null, { status: 502 }))
    .mockResolvedValueOnce(
      Response.json({ ...report, conditions: manual, status, recommendations: [] }),
    );
  vi.stubGlobal('fetch', fetch);
  render(<Recommendations confirmed={manual} />);
  await user.click(run());
  expect(await screen.findByRole('alert')).toBeTruthy();
  await user.click(run());
  expect(JSON.parse(fetch.mock.calls[1][1].body)).toEqual(manual);
  expect((await screen.findByRole('status')).textContent).toMatch(message);
  expect(screen.queryByRole('article')).toBeNull();
});
it('일부 성향이 빠진 잘못된 성공 응답을 거부한다', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValue(
        Response.json({ ...report, recommendations: report.recommendations.slice(1) }),
      ),
  );
  render(<Recommendations confirmed={conditions} />);
  await userEvent.setup().click(run());
  expect(await screen.findByRole('alert')).toBeTruthy();
  expect(screen.queryByRole('article')).toBeNull();
});
it('조건 변경으로 취소한 요청이 뒤늦게 완료되어도 이전 추천을 표시하지 않는다', async () => {
  const user = userEvent.setup();
  let finish!: (response: Response) => void;
  const fetch = vi
    .fn()
    .mockResolvedValueOnce(Response.json(conditions))
    .mockImplementationOnce(
      () =>
        new Promise<Response>((resolve) => {
          finish = resolve;
        }),
    );
  vi.stubGlobal('fetch', fetch);
  const view = render(<AnalysisConditions selectedSymbols={conditions.symbols} />);
  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  view.rerender(<AnalysisConditions comparing selectedSymbols={conditions.symbols} />);
  await user.click(run());
  expect(screen.getByRole('button', { name: '계산 중…' })).toBeTruthy();
  view.rerender(<AnalysisConditions comparing selectedSymbols={['SPY']} />);
  expect(fetch.mock.calls[1][1].signal.aborted).toBe(true);
  await act(async () => finish(Response.json(report)));
  expect(screen.queryByRole('article')).toBeNull();
});
