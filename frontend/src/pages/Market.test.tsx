import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import { Market } from './Market';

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
