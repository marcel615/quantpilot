import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import AnalysisDemo from './AnalysisDemo';

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it('shows the service message of a common error and a general message for anything else', async () => {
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
      .mockRejectedValueOnce(new TypeError('Failed to fetch'))
      .mockResolvedValueOnce(Response.json({ cumulativeReturn: 0.1, maximumDrawdown: 0.25 })),
  );
  const user = userEvent.setup();
  render(<AnalysisDemo />);
  const run = screen.getByRole('button', { name: '예제 분석 실행' });

  await user.click(run);
  expect((await screen.findByRole('alert')).textContent).toBe(
    '분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.',
  );

  await user.click(run);
  expect((await screen.findByRole('alert')).textContent).toContain('다시 시도하세요.');

  await user.click(run);
  expect((await screen.findByRole('alert')).textContent).toContain('다시 시도하세요.');

  await user.click(run);
  expect(await screen.findByText('10%')).toBeTruthy();
  expect(screen.queryByRole('alert')).toBeNull();
});
