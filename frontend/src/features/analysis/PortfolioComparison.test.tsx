import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import type { Confirmed } from './conditionsModel';
import { PortfolioComparison } from './PortfolioComparison';

const confirmed: Confirmed = {
  symbols: ['NVDA', 'SPY'],
  period: { startDate: '2023-01-02', endDate: '2025-12-31' },
  riskTarget: 'MAX_DRAWDOWN',
  weights: {
    mode: 'AUTO',
    minimumWeightPercent: 0,
    allocations: [
      { symbol: 'NVDA', weightPercent: 60 },
      { symbol: 'SPY', weightPercent: 40 },
    ],
  },
};

const metrics = (cumulativeReturn: number) => ({
  cumulativeReturn,
  annualizedVolatility: 0.2,
  maxDrawdown: { value: 0.18, peakDate: '2024-07-10', troughDate: '2024-08-07' },
});
const difference = (value: number) => ({
  cumulativeReturnPoints: value,
  annualizedVolatilityPoints: -value / 2,
  maxDrawdownPoints: 0,
});
const asset = (symbol: string, weightPercent: number) => ({
  symbol,
  kind: 'ASSET',
  weightPercent,
});
const cash = (weightPercent: number) => ({ symbol: null, kind: 'CASH', weightPercent });

const cashScenario = {
  name: '비교 조합 1',
  type: 'CASH',
  positions: [asset('NVDA', 48), asset('SPY', 32), cash(20)],
  metrics: metrics(0.3),
  versusBase: difference(-10),
  matchedCash: null,
  versusMatchedCash: null,
};
const candidateScenario = {
  name: '비교 조합 2',
  type: 'CANDIDATE',
  positions: [asset('NVDA', 54), asset('SPY', 36), asset('GLD', 10)],
  metrics: metrics(0.45),
  versusBase: difference(5),
  matchedCash: {
    cashPercent: 10,
    positions: [asset('NVDA', 54), asset('SPY', 36), cash(10)],
    metrics: metrics(0.36),
    versusBase: difference(-4),
  },
  versusMatchedCash: difference(9),
};
const report = (...scenarios: unknown[]) => ({
  conditions: confirmed,
  dataPeriod: { startDate: '2023-01-03', endDate: '2025-12-31', tradingDays: 752, returnDays: 751 },
  base: { positions: [asset('NVDA', 60), asset('SPY', 40)], metrics: metrics(0.4) },
  scenarios,
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const run = () => screen.getByRole('button', { name: /성과 비교 실행|다시 비교/ });
const add = (user: ReturnType<typeof userEvent.setup>) =>
  user.click(screen.getByRole('button', { name: '비교 조합 추가' }));

it('compares a cash scenario and shows differences in percentage points', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(report(cashScenario)));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);

  expect((run() as HTMLButtonElement).disabled).toBe(true);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '20');
  await user.click(run());

  const table = await screen.findByRole('table', { name: '조합별 성과 비교' });
  const [url, request] = fetch.mock.calls[0];
  expect(url).toBe('/api/analysis/comparison');
  expect(JSON.parse(request.body)).toEqual({
    symbols: ['NVDA', 'SPY'],
    period: confirmed.period,
    riskTarget: 'MAX_DRAWDOWN',
    weights: { mode: 'MANUAL', allocations: confirmed.weights.allocations },
    scenarios: [{ name: '비교 조합 1', type: 'CASH', cashPercent: 20 }],
  });
  const text = table.textContent ?? '';
  expect(text).toContain('NVDA 60%, SPY 40%');
  expect(text).toContain('NVDA 48%, SPY 32%, 현금 20%');
  expect(text).toContain('40.00%');
  expect(text).toContain('30.00%');
  expect(text).toContain('-10.00%p');
  expect(text).toContain('+5.00%p');
  expect(text).toContain('2024-07-10 → 2024-08-07');
  expect(screen.queryByText(/효과 분해/)).toBeNull();
  expect(screen.getByText(/같은 거래일을/).textContent).toContain('거래일 752일');
});

it('splits a candidate effect into the risky-asset reduction and the new asset', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(report(candidateScenario)));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);

  await add(user);
  await user.selectOptions(screen.getByLabelText('1번 조합 유형'), 'CANDIDATE');
  await user.clear(screen.getByLabelText('1번 조합 이름'));
  await user.type(screen.getByLabelText('1번 조합 이름'), '비교 조합 2');
  await user.type(screen.getByLabelText('1번 조합 종목 1'), 'gld ');
  await user.type(screen.getByLabelText('1번 조합 종목 1 비중(%)'), '10');
  await user.click(run());

  const split = await screen.findByRole('table', { name: '비교 조합 2 효과 분해' });
  expect(JSON.parse(fetch.mock.calls[0][1].body).scenarios).toEqual([
    {
      name: '비교 조합 2',
      type: 'CANDIDATE',
      candidates: [{ symbol: 'GLD', weightPercent: 10 }],
    },
  ]);
  const rows = within(split).getAllByRole('row');
  expect(rows[1].textContent).toBe('누적 수익률-4.00%p+9.00%p+5.00%p');
  expect(rows[2].textContent).toBe('연환산 변동성+2.00%p-4.50%p-2.50%p');
});

it('prefills a weight adjustment with the confirmed symbols and sends the new weights', async () => {
  const fetch = vi.fn().mockResolvedValue(
    Response.json(
      report({
        ...cashScenario,
        type: 'WEIGHT_ADJUSTMENT',
        positions: [asset('NVDA', 50), asset('SPY', 50)],
      }),
    ),
  );
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);

  await add(user);
  await user.selectOptions(screen.getByLabelText('1번 조합 유형'), 'WEIGHT_ADJUSTMENT');
  expect((screen.getByLabelText('1번 조합 NVDA 비중(%)') as HTMLInputElement).value).toBe('60');
  expect(screen.queryByLabelText('1번 조합 종목 1')).toBeNull();
  await user.clear(screen.getByLabelText('1번 조합 NVDA 비중(%)'));
  await user.type(screen.getByLabelText('1번 조합 NVDA 비중(%)'), '50');
  await user.clear(screen.getByLabelText('1번 조합 SPY 비중(%)'));
  await user.type(screen.getByLabelText('1번 조합 SPY 비중(%)'), '50');
  await user.click(run());

  await screen.findByRole('table', { name: '조합별 성과 비교' });
  expect(JSON.parse(fetch.mock.calls[0][1].body).scenarios[0]).toEqual({
    name: '비교 조합 1',
    type: 'WEIGHT_ADJUSTMENT',
    allocations: [
      { symbol: 'NVDA', weightPercent: 50 },
      { symbol: 'SPY', weightPercent: 50 },
    ],
  });
});

it('limits the scenarios and removes one without touching the others', async () => {
  vi.stubGlobal('fetch', vi.fn());
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);

  for (let index = 0; index < 5; index += 1) await add(user);
  expect(
    (screen.getByRole('button', { name: '비교 조합 추가' }) as HTMLButtonElement).disabled,
  ).toBe(true);
  expect(screen.getByText('5/5개')).toBeTruthy();

  await user.click(screen.getByRole('button', { name: '2번 조합 제거' }));

  expect(screen.getByText('4/5개')).toBeTruthy();
  expect(
    (screen.getAllByLabelText(/조합 이름$/) as HTMLInputElement[]).map((input) => input.value),
  ).toEqual(['비교 조합 1', '비교 조합 3', '비교 조합 4', '비교 조합 5']);
});

it('does not send non-numeric weights and shows server field errors under their scenario', async () => {
  const fetch = vi.fn().mockResolvedValue(
    Response.json(
      {
        code: 'ANALYSIS_INVALID_CONDITIONS',
        message: '분석 조건을 확인해 주세요.',
        errors: [
          { field: 'scenarios[1].cashPercent', message: '현금 비중은 100% 미만이어야 합니다.' },
          { field: 'scenarios', message: '비교 조합은 최대 5개까지 추가할 수 있습니다.' },
        ],
      },
      { status: 400 },
    ),
  );
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), 'abc');

  await user.click(run());

  expect(fetch).not.toHaveBeenCalled();
  expect(
    within(screen.getByRole('group', { name: '1번 조합' })).getByText('비중은 숫자로 입력하세요.'),
  ).toBeTruthy();

  await user.clear(screen.getByLabelText('1번 조합 현금 비중(%)'));
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '10');
  await user.type(screen.getByLabelText('2번 조합 현금 비중(%)'), '100');
  await user.click(run());

  const second = screen.getByRole('group', { name: '2번 조합' });
  expect(await within(second).findByText('현금 비중은 100% 미만이어야 합니다.')).toBeTruthy();
  expect(screen.getByText('비교 조합은 최대 5개까지 추가할 수 있습니다.')).toBeTruthy();
  expect(within(screen.getByRole('group', { name: '1번 조합' })).queryByRole('alert')).toBeNull();
  expect((screen.getByLabelText('2번 조합 현금 비중(%)') as HTMLInputElement).value).toBe('100');
});

it('lists the symbols that lack prices instead of showing a result', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json(
        {
          code: 'ANALYSIS_INSUFFICIENT_DATA',
          message: '분석에 필요한 가격 데이터가 부족합니다.',
          errors: [
            {
              field: 'scenarios[0].candidates[0].symbol',
              message: 'GLD: 2024-03-01 포함 2개 거래일의 가격이 없어 분석할 수 없습니다.',
            },
          ],
        },
        { status: 422 },
      ),
    ),
  );
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '10');

  await user.click(run());

  const alert = await screen.findByText(/GLD: 2024-03-01/);
  expect(alert.closest('[role="alert"]')?.textContent).toContain('가격 데이터가 부족해');
  expect(screen.queryByRole('table', { name: '조합별 성과 비교' })).toBeNull();
});

it('shows the server message or a generic one when the comparison fails', async () => {
  const fetch = vi
    .fn()
    .mockResolvedValueOnce(
      Response.json(
        {
          code: 'ANALYSIS_DATA_SOURCE_UNAVAILABLE',
          message: '시세 공급원을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
          errors: [],
        },
        { status: 502 },
      ),
    )
    .mockResolvedValueOnce(Response.json(report(cashScenario, candidateScenario)))
    .mockRejectedValueOnce(new TypeError('network'));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '10');

  await user.click(run());
  expect((await screen.findByRole('alert')).textContent).toBe(
    '시세 공급원을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
  );

  // An answer that does not match the request (here two scenarios for one) is not shown.
  await user.click(run());
  expect((await screen.findByRole('alert')).textContent).toContain('성과 비교를 하지 못했습니다');
  expect(screen.queryByRole('table', { name: '조합별 성과 비교' })).toBeNull();

  await user.click(run());
  expect((await screen.findByRole('alert')).textContent).toContain('성과 비교를 하지 못했습니다');
});

it('disables the inputs while comparing and drops the result when an input changes', async () => {
  let release: (response: Response) => void = () => undefined;
  const fetch = vi
    .fn()
    .mockReturnValueOnce(new Promise<Response>((resolve) => (release = resolve)));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '20');

  await user.click(run());

  const button = screen.getByRole('button', { name: '비교 중…' });
  expect((button as HTMLButtonElement).disabled).toBe(true);
  expect(screen.getByLabelText('1번 조합 현금 비중(%)').matches(':disabled')).toBe(true);
  expect(fetch).toHaveBeenCalledTimes(1);

  release(Response.json(report(cashScenario)));
  expect(await screen.findByRole('table', { name: '조합별 성과 비교' })).toBeTruthy();
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '5');
  expect(screen.queryByRole('table', { name: '조합별 성과 비교' })).toBeNull();
});

it('does not submit the surrounding conditions form when Enter is pressed in an input', async () => {
  const submit = vi.fn((event: { preventDefault: () => void }) => event.preventDefault());
  const user = userEvent.setup();
  render(
    <form onSubmit={submit}>
      <PortfolioComparison confirmed={confirmed} />
      <button type="submit">확인</button>
    </form>,
  );
  await add(user);

  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '20{Enter}');

  expect(submit).not.toHaveBeenCalled();
});

it('aborts the pending request when it is removed', async () => {
  let signal: AbortSignal | null | undefined;
  vi.stubGlobal(
    'fetch',
    vi.fn((_url: string, init: RequestInit) => {
      signal = init.signal;
      return new Promise<Response>(() => undefined);
    }),
  );
  const user = userEvent.setup();
  const view = render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '20');
  await user.click(run());

  view.unmount();

  expect(signal?.aborted).toBe(true);
});

it('sends the trimmed name and accepts the answer under it', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(report({ ...cashScenario, name: '현금' })));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.clear(screen.getByLabelText('1번 조합 이름'));
  await user.type(screen.getByLabelText('1번 조합 이름'), '\u00a0현금\u00a0');
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '20');

  await user.click(run());

  await screen.findByRole('table', { name: '조합별 성과 비교' });
  expect(JSON.parse(fetch.mock.calls[0][1].body).scenarios[0].name).toBe('현금');
});

it('ties a scenario error to its inputs', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json(
        {
          code: 'ANALYSIS_INVALID_CONDITIONS',
          message: '분석 조건을 확인해 주세요.',
          errors: [
            { field: 'scenarios[0].cashPercent', message: '현금 비중은 100% 미만이어야 합니다.' },
          ],
        },
        { status: 400 },
      ),
    ),
  );
  const user = userEvent.setup();
  render(<PortfolioComparison confirmed={confirmed} />);
  await add(user);
  await user.type(screen.getByLabelText('1번 조합 현금 비중(%)'), '100');

  await user.click(run());

  const message = await screen.findByText('현금 비중은 100% 미만이어야 합니다.');
  const input = screen.getByLabelText('1번 조합 현금 비중(%)');
  expect(input.getAttribute('aria-invalid')).toBe('true');
  expect(
    document.getElementById(input.getAttribute('aria-describedby') ?? '')?.contains(message),
  ).toBe(true);
});
