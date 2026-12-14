import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../features/auth/index';
import { Market, MarketDetail } from './Market';

const SIGNED_OUT = Response.json(
  { code: 'AUTH_REQUIRED', message: '로그인이 필요합니다.', errors: [] },
  { status: 401 },
);

// The login check every screen with watchlist buttons makes first is answered "signed out"; the rest is the test's.
function stubCatalog(handler: (path: string) => Response | Promise<Response>) {
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string) =>
      Promise.resolve(path === '/api/auth/me' ? SIGNED_OUT.clone() : handler(path)),
    ),
  );
}

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

it('offers retry for an invalid catalog response and links to a recovered result', async () => {
  const instrument = {
    symbol: 'NVDA',
    name: 'NVIDIA Corporation',
    type: 'STOCK',
    exchange: 'Nasdaq',
    sector: 'Technology',
    classification: 'Semiconductors',
    tradingViewSymbol: 'NASDAQ:NVDA',
  };
  let catalogCalls = 0;
  stubCatalog(() => {
    catalogCalls += 1;
    return catalogCalls === 1
      ? Response.json({ instruments: null })
      : Response.json({
          instruments: [instrument],
          classifications: ['Semiconductors'],
          total: 1,
          nextOffset: null,
        });
  });
  const user = userEvent.setup();
  render(
    <AuthProvider>
      <Market symbol={null} selectedSymbols={['SPY']} />
    </AuthProvider>,
  );

  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 목록을 불러오지 못했습니다.',
  );
  await user.click(screen.getByRole('button', { name: '다시 시도' }));

  const detail = await screen.findByRole('link', { name: /NVDA NVIDIA Corporation/ });
  expect(detail.getAttribute('href')).toBe('#/market/detail?symbol=NVDA&selected=SPY');
  expect(screen.queryByRole('alert')).toBeNull();
});

it('shows a missing instrument only for the service error code and offers retry otherwise', async () => {
  const answers = [
    () =>
      Response.json(
        { code: 'MARKET_INSTRUMENT_NOT_FOUND', message: '지원하지 않는 종목입니다.', errors: [] },
        { status: 404 },
      ),
    () => new Response('<html>Not Found</html>', { status: 404 }),
    () =>
      Response.json(
        {
          code: 'MARKET_CATALOG_UNAVAILABLE',
          message: '종목 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.',
          errors: [],
        },
        { status: 503 },
      ),
  ];
  stubCatalog(() => (answers.shift() ?? answers[0])());

  const missing = render(
    <AuthProvider>
      <MarketDetail symbol="NOPE" selectedSymbols={[]} />
    </AuthProvider>,
  );
  expect(await screen.findByText('종목 정보를 찾을 수 없습니다')).toBeTruthy();
  missing.unmount();

  const proxied = render(
    <AuthProvider>
      <MarketDetail symbol="NVDA" selectedSymbols={[]} />
    </AuthProvider>,
  );
  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 정보를 불러오지 못했습니다.',
  );
  proxied.unmount();

  render(
    <AuthProvider>
      <MarketDetail symbol="NVDA" selectedSymbols={[]} />
    </AuthProvider>,
  );
  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 정보를 불러오지 못했습니다.',
  );
  expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
});
