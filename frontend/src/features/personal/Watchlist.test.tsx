import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import { MarketDetail } from '../../pages/Market';
import Watchlist from './Watchlist';
import { apiError, stubApi } from './testApi';

const nvda = {
  symbol: 'NVDA',
  name: 'NVIDIA Corporation',
  type: 'STOCK',
  exchange: 'Nasdaq',
  sector: 'Technology',
  classification: 'Semiconductors',
  tradingViewSymbol: 'NASDAQ:NVDA',
};
const item = { ...nvda, addedAt: '2026-12-14T00:00:00Z' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

function renderWatchlist() {
  return render(
    <AuthProvider>
      <Watchlist />
    </AuthProvider>,
  );
}

it('asks a signed-out visitor to log in instead of showing a list', async () => {
  stubApi({
    'GET /api/auth/me': () => apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.'),
  });
  renderWatchlist();

  expect(await screen.findByText('로그인하면 내 정보를 저장하고 볼 수 있습니다.')).toBeTruthy();
  expect(screen.getByRole('link', { name: '로그인' }).getAttribute('href')).toBe('#/login');
});

it('lists the watchlist, unregisters a symbol and shows the empty state afterwards', async () => {
  let items = [item];
  const api = stubApi({
    'GET /api/watchlist': () => Response.json({ items }),
    'DELETE /api/watchlist/NVDA': () => {
      items = [];
      return new Response(null, { status: 204 });
    },
  });
  const user = userEvent.setup();
  renderWatchlist();

  const link = await screen.findByRole('link', { name: /NVDA NVIDIA Corporation/ });
  expect(link.getAttribute('href')).toBe('#/market/detail?symbol=NVDA');
  await user.click(screen.getByRole('button', { name: 'NVDA 관심 종목 해제' }));

  expect(await screen.findByText('표시할 관심 종목이 없습니다')).toBeTruthy();
  expect(api.sent('DELETE /api/watchlist/NVDA')).toHaveLength(1);
  expect(screen.getByRole('link', { name: '종목 둘러보기' }).getAttribute('href')).toBe('#/market');
});

it('offers retry when the list cannot be read and keeps the list when unregistering fails', async () => {
  let failing = true;
  stubApi({
    'GET /api/watchlist': () =>
      failing ? new Response('', { status: 503 }) : Response.json({ items: [item] }),
    'DELETE /api/watchlist/NVDA': () => new Response('', { status: 500 }),
  });
  const user = userEvent.setup();
  renderWatchlist();

  expect((await screen.findByRole('alert')).textContent).toBe('관심 종목을 불러오지 못했습니다.');
  failing = false;
  await user.click(screen.getByRole('button', { name: '다시 시도' }));
  await user.click(await screen.findByRole('button', { name: 'NVDA 관심 종목 해제' }));

  expect((await screen.findByRole('alert')).textContent).toContain(
    '관심 종목을 해제하지 못했습니다.',
  );
  expect(screen.getByRole('link', { name: /NVDA NVIDIA Corporation/ })).toBeTruthy();
});

it('ends the signed-in state when the session turns out to be over', async () => {
  stubApi({ 'GET /api/watchlist': () => apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.') });
  renderWatchlist();

  expect(await screen.findByText('로그인하면 내 정보를 저장하고 볼 수 있습니다.')).toBeTruthy();
});

function renderDetail() {
  return render(
    <AuthProvider>
      <MarketDetail symbol="NVDA" selectedSymbols={[]} />
    </AuthProvider>,
  );
}

it('registers and unregisters an instrument from its detail screen', async () => {
  let registered: unknown[] = [];
  const api = stubApi({
    'GET /api/market/instruments/NVDA': () => Response.json(nvda),
    'GET /api/watchlist': () => Response.json({ items: registered }),
    'POST /api/watchlist': () => {
      registered = [item];
      return Response.json(item, { status: 201 });
    },
    'DELETE /api/watchlist/NVDA': () => new Response(null, { status: 204 }),
  });
  const user = userEvent.setup();
  renderDetail();

  await user.click(await screen.findByRole('button', { name: 'NVDA 관심 종목 등록' }));
  const unregister = await screen.findByRole('button', { name: 'NVDA 관심 종목 해제' });
  expect(unregister.getAttribute('aria-pressed')).toBe('true');
  expect(api.sent('POST /api/watchlist')).toEqual([{ symbol: 'NVDA' }]);

  await user.click(unregister);
  expect(await screen.findByRole('button', { name: 'NVDA 관심 종목 등록' })).toBeTruthy();
});

it('treats a duplicate registration as registered and explains a refused one', async () => {
  const answers = [
    () => apiError(409, 'WATCHLIST_ALREADY_REGISTERED', '이미 관심 종목입니다.'),
    () => apiError(409, 'WATCHLIST_LIMIT_EXCEEDED', '관심 종목은 100개까지 등록할 수 있습니다.'),
  ];
  stubApi({
    'GET /api/market/instruments/NVDA': () => Response.json(nvda),
    'GET /api/watchlist': () => Response.json({ items: [] }),
    'POST /api/watchlist': () => (answers.shift() ?? answers[0])(),
    'DELETE /api/watchlist/NVDA': () => new Response(null, { status: 204 }),
  });
  const user = userEvent.setup();
  renderDetail();

  await user.click(await screen.findByRole('button', { name: 'NVDA 관심 종목 등록' }));
  const unregister = await screen.findByRole('button', { name: 'NVDA 관심 종목 해제' });
  await user.click(unregister);
  await user.click(await screen.findByRole('button', { name: 'NVDA 관심 종목 등록' }));

  const alert = await screen.findByRole('alert');
  expect(within(alert.parentElement as HTMLElement).getByText(/100개까지/)).toBeTruthy();
  expect(screen.getByRole('button', { name: 'NVDA 관심 종목 등록' })).toBeTruthy();
});

it('points a signed-out visitor to the login from the detail screen', async () => {
  stubApi({
    'GET /api/auth/me': () => apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.'),
    'GET /api/market/instruments/NVDA': () => Response.json(nvda),
  });
  renderDetail();

  const link = await screen.findByRole('link', { name: '로그인하고 관심 종목 등록' });
  expect(link.getAttribute('href')).toBe('#/login');
});
