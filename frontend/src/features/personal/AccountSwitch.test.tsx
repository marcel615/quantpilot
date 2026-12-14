import { act, cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import PortfolioForm from './PortfolioForm';
import Watchlist from './Watchlist';
import { alice, stubApi } from './testApi';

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
