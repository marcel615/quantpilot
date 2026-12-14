import { act, cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import PortfolioForm from './PortfolioForm';
import Watchlist from './Watchlist';
import { alice, apiError, stubApi } from './testApi';

const bob = { id: 'u-2', email: 'bob@example.com', nickname: '밥' };
const nvda = {
  symbol: 'NVDA',
  name: 'NVIDIA Corporation',
  type: 'STOCK',
  exchange: 'Nasdaq',
  sector: 'Technology',
  classification: 'Semiconductors',
  tradingViewSymbol: 'NASDAQ:NVDA',
  addedAt: '2026-12-14T00:00:00Z',
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

// Another tab signs in as someone else; this tab learns it when it comes back into view.
async function returnToTab() {
  await act(async () => {
    document.dispatchEvent(new Event('visibilitychange'));
  });
}

it("does not keep the previous account's watchlist when another account signs in", async () => {
  let current = alice;
  const api = stubApi({
    'GET /api/auth/me': () => Response.json(current),
    'GET /api/watchlist': () => Response.json({ items: current === alice ? [nvda] : [] }),
  });
  render(
    <AuthProvider>
      <Watchlist />
    </AuthProvider>,
  );
  expect(await screen.findByRole('link', { name: /NVDA NVIDIA Corporation/ })).toBeTruthy();

  current = bob;
  await returnToTab();

  expect(await screen.findByText('표시할 관심 종목이 없습니다')).toBeTruthy();
  expect(screen.queryByRole('link', { name: /NVDA NVIDIA Corporation/ })).toBeNull();
  expect(api.sent('GET /api/watchlist')).toHaveLength(2);
});

it("does not let a form filled in for one account be submitted as another's", async () => {
  let current = alice;
  const api = stubApi({
    'GET /api/auth/me': () => Response.json(current),
    'POST /api/portfolios': () => new Response('', { status: 500 }),
  });
  const user = userEvent.setup();
  render(
    <AuthProvider>
      <PortfolioForm kind="PLAN" id={null} prefill={null} />
    </AuthProvider>,
  );
  const name = await screen.findByLabelText('계획 이름 (40자 이내)');
  await user.type(name, '앨리스의 계획');

  current = bob;
  await returnToTab();

  expect(((await screen.findByLabelText('계획 이름 (40자 이내)')) as HTMLInputElement).value).toBe(
    '',
  );
  expect(api.sent('POST /api/portfolios')).toHaveLength(0);
});

it('names the account it shows, and re-reads the login when the server says the session is another one', async () => {
  let current = alice;
  const api = stubApi({
    'GET /api/auth/me': () => Response.json(current),
    // The server compares the account named by the screen with the one of the session.
    'POST /api/portfolios': (_body, headers) =>
      headers.get('X-QuantPilot-Account') === current.id
        ? Response.json({}, { status: 500 })
        : apiError(409, 'AUTH_ACCOUNT_CHANGED', '다른 탭에서 계정이 바뀌었습니다.'),
  });
  const user = userEvent.setup();
  render(
    <AuthProvider>
      <PortfolioForm kind="PLAN" id={null} prefill={null} />
    </AuthProvider>,
  );
  await user.type(await screen.findByLabelText('계획 이름 (40자 이내)'), '앨리스의 계획');
  await user.type(screen.getByLabelText('종목 티커'), 'nvda');
  await user.type(screen.getByLabelText('목표 비중(%)'), '100');

  // Another tab signed in as bob; this tab has not heard of it yet and the user saves.
  current = bob;
  await user.click(screen.getByRole('button', { name: '저장' }));

  expect(
    api.calls
      .find((call) => call.key === 'POST /api/portfolios')
      ?.headers.get('X-QuantPilot-Account'),
  ).toBe('u-1');
  // The refusal made the screen read the login again, and bob's screen starts empty.
  await waitFor(() =>
    expect((screen.getByLabelText('계획 이름 (40자 이내)') as HTMLInputElement).value).toBe(''),
  );
  expect(api.sent('GET /api/auth/me').length).toBeGreaterThanOrEqual(2);
});
