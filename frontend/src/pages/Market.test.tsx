import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import { Market, MarketDetail } from './Market';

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
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockImplementationOnce(() => Promise.resolve(Response.json({ instruments: null })))
      .mockImplementation(() =>
        Promise.resolve(
          Response.json({
            instruments: [instrument],
            classifications: ['Semiconductors'],
            total: 1,
            nextOffset: null,
          }),
        ),
      ),
  );
  const user = userEvent.setup();
  render(<Market symbol={null} selectedSymbols={['SPY']} />);

  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 목록을 불러오지 못했습니다.',
  );
  await user.click(screen.getByRole('button', { name: '다시 시도' }));

  const detail = await screen.findByRole('link', { name: /NVDA NVIDIA Corporation/ });
  expect(detail.getAttribute('href')).toBe('#/market/detail?symbol=NVDA&selected=SPY');
  expect(screen.queryByRole('alert')).toBeNull();
});

it('shows a missing instrument only for the service error code and offers retry otherwise', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(
        Response.json(
          {
            code: 'MARKET_INSTRUMENT_NOT_FOUND',
            message: '지원하지 않는 종목입니다.',
            errors: [],
          },
          { status: 404 },
        ),
      )
      .mockResolvedValueOnce(new Response('<html>Not Found</html>', { status: 404 }))
      .mockResolvedValueOnce(
        Response.json(
          {
            code: 'MARKET_CATALOG_UNAVAILABLE',
            message: '종목 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.',
            errors: [],
          },
          { status: 503 },
        ),
      ),
  );

  const missing = render(<MarketDetail symbol="NOPE" selectedSymbols={[]} />);
  expect(await screen.findByText('종목 정보를 찾을 수 없습니다')).toBeTruthy();
  missing.unmount();

  const proxied = render(<MarketDetail symbol="NVDA" selectedSymbols={[]} />);
  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 정보를 불러오지 못했습니다.',
  );
  proxied.unmount();

  render(<MarketDetail symbol="NVDA" selectedSymbols={[]} />);
  expect((await screen.findByRole('alert')).textContent).toContain(
    '종목 정보를 불러오지 못했습니다.',
  );
  expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
});
