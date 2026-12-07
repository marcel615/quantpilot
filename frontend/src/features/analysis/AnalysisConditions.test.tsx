import { useLayoutEffect } from 'react';
import { act, cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import { AnalysisConditions } from './AnalysisConditions';
import { useConditionSubmission } from './useConditionSubmission';

const symbols = ['NVDA', 'SPY'];
const confirmed = {
  symbols,
  period: { startDate: '2021-01-02', endDate: '2024-01-02' },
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

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it('shows the API confirmation and clears it when the inputs change', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(confirmed));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={symbols} />);

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));

  const confirmation = await screen.findByRole('region', { name: '확정된 분석 조건' });
  expect(confirmation.textContent).toContain('2021-01-02 ~ 2024-01-02');
  expect(screen.getByRole('region', { name: '편입 성과 비교' })).toBeTruthy();
  expect(fetch).toHaveBeenCalledTimes(1);
  const [url, request] = fetch.mock.calls[0];
  expect(url).toBe('/api/analysis/conditions');
  expect(JSON.parse(request.body)).toMatchObject({
    symbols,
    weights: { mode: 'AUTO', minimumWeightPercent: 0 },
  });

  const minimum = screen.getByLabelText('종목별 최소 비중 (%, 선택)');
  await user.type(minimum, '1');
  await user.clear(minimum);
  expect(screen.queryByRole('region', { name: '확정된 분석 조건' })).toBeNull();
  expect(screen.queryByRole('region', { name: '편입 성과 비교' })).toBeNull();
});

it('preserves the weight after rejection and handles an invalid response on retry', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(
        Response.json(
          {
            code: 'ANALYSIS_INVALID_CONDITIONS',
            message: '분석 조건을 확인해 주세요.',
            errors: [
              { field: 'weights.minimumWeightPercent', message: '최소 비중이 너무 큽니다.' },
            ],
          },
          { status: 400 },
        ),
      )
      .mockResolvedValueOnce(Response.json({ ...confirmed, weights: {} })),
  );
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={symbols} />);
  const minimum = screen.getByLabelText<HTMLInputElement>('종목별 최소 비중 (%, 선택)');
  await user.type(minimum, '60');

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  expect((await screen.findByRole('alert')).textContent).toContain('최소 비중이 너무 큽니다.');
  expect(minimum.value).toBe('60');

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  expect((await screen.findByRole('alert')).textContent).toContain('다시 시도하세요.');
  expect(screen.queryByRole('region', { name: '확정된 분석 조건' })).toBeNull();
});

it('shows an unreadable-request error under the form and keeps what was typed', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue(
      Response.json(
        {
          code: 'REQUEST_BODY_UNREADABLE',
          message: '요청 본문의 형식이 올바르지 않습니다.',
          errors: [{ field: 'body', message: '요청 본문의 형식이 올바르지 않습니다.' }],
        },
        { status: 400 },
      ),
    ),
  );
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={symbols} />);
  const minimum = screen.getByLabelText<HTMLInputElement>('종목별 최소 비중 (%, 선택)');
  await user.type(minimum, '5');

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));

  expect((await screen.findByRole('alert')).textContent).toContain(
    '요청 본문의 형식이 올바르지 않습니다.',
  );
  expect(minimum.value).toBe('5');
});

it('shows the service message for a service failure and a fallback when the body is not the common JSON', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(
        Response.json(
          {
            code: 'ANALYSIS_UNAVAILABLE',
            message: '분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
            errors: [],
          },
          { status: 502 },
        ),
      )
      .mockResolvedValueOnce(new Response('<html>Bad Gateway</html>', { status: 502 }))
      .mockResolvedValueOnce(
        Response.json({ errors: [{ field: 'symbols', message: '구형' }] }, { status: 400 }),
      ),
  );
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={symbols} />);
  const submit = screen.getByRole('button', { name: '분석 조건 확인' });

  await user.click(submit);
  expect((await screen.findByRole('alert')).textContent).toBe(
    '분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
  );

  await user.click(submit);
  expect((await screen.findByRole('alert')).textContent).toContain('다시 시도하세요.');

  await user.click(submit);
  const failure = await screen.findByRole('alert');
  expect(failure.textContent).toContain('다시 시도하세요.');
  expect(failure.textContent).not.toContain('구형');
});

it('ignores an obsolete response even when the form returns to the same value', async () => {
  let finishOld!: (response: Response) => void;
  const waitForOld = new Promise<Response>((resolve) => {
    finishOld = resolve;
  });
  const fetch = vi
    .fn()
    .mockReturnValueOnce(waitForOld)
    .mockResolvedValueOnce(Response.json(confirmed));
  vi.stubGlobal('fetch', fetch);
  const user = userEvent.setup();
  render(<AnalysisConditions selectedSymbols={symbols} />);

  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  const minimum = screen.getByLabelText('종목별 최소 비중 (%, 선택)');
  await user.type(minimum, '1');
  await user.clear(minimum);
  await user.click(screen.getByRole('button', { name: '분석 조건 확인' }));
  const current = await screen.findByRole('region', { name: '확정된 분석 조건' });
  expect(current.textContent).toContain('2021-01-02');

  await act(async () =>
    finishOld(
      Response.json({
        ...confirmed,
        period: { ...confirmed.period, startDate: '2020-01-02' },
      }),
    ),
  );
  expect(screen.getByRole('region', { name: '확정된 분석 조건' }).textContent).toContain(
    '2021-01-02',
  );
  expect(fetch.mock.calls[0][1].signal.aborted).toBe(true);
});

it('keeps a new request started before the previous revision effect is cleaned up', async () => {
  const fetch = vi.fn().mockResolvedValue(Response.json(confirmed));
  vi.stubGlobal('fetch', fetch);

  function SubmitAfterCommit({ enabled }: { enabled: boolean }) {
    const { result, submit } = useConditionSubmission(enabled ? 'current' : 'previous');
    useLayoutEffect(() => {
      if (enabled && result === undefined) void submit([]);
    }, [enabled, result, submit]);
    return <output>{result?.status}</output>;
  }
  const { rerender } = render(<SubmitAfterCommit enabled={false} />);
  rerender(<SubmitAfterCommit enabled />);

  await screen.findByText('confirmed');
  expect(fetch).toHaveBeenCalledTimes(1);
  expect(fetch.mock.calls[0][1].signal.aborted).toBe(false);
});
