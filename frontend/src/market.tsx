import { useEffect, useState } from 'react';

export const MAX_ANALYSIS_SYMBOLS = 40;
export const MARKET_PAGE_SIZE = 24;
export type InstrumentSymbol = string;
export type SymbolProps = {
  symbol: InstrumentSymbol | null;
  selectedSymbols: readonly InstrumentSymbol[];
};

export type Instrument = {
  symbol: InstrumentSymbol;
  name: string;
  type: 'STOCK' | 'ETF';
  exchange: string;
  sector: string;
  classification: string;
  tradingViewSymbol: string;
};

export type SearchResult = {
  instruments: Instrument[];
  classifications: string[];
  total: number;
  nextOffset: number | null;
};

const instrumentsUrl = '/api/market/instruments';
const symbolPattern = /^[A-Z0-9]{1,12}(?:[.-][A-Z0-9]{1,4})?$/;

export function parseSymbol(value: string | null): InstrumentSymbol | null {
  return value !== null && symbolPattern.test(value) ? value : null;
}

export function marketSearchUrl(query: string, type = '', classification = '', offset = 0) {
  const params = new URLSearchParams({ q: query, type, classification, offset: String(offset) });
  return instrumentsUrl + '?' + params;
}

export function instrumentUrl(symbol: InstrumentSymbol) {
  return instrumentsUrl + '/' + encodeURIComponent(symbol);
}

export function selectionUrl(symbols: readonly InstrumentSymbol[]) {
  return symbols.length === 0 ? null
    : instrumentsUrl + '/selection?' + new URLSearchParams({ symbols: symbols.join(',') });
}

type Lookup<T> =
  | { status: 'idle' | 'loading' | 'missing' | 'error' }
  | { status: 'ready'; data: T };

export function useMarketLookup<T>(url: string | null): Lookup<T> & { retry: () => void } {
  const [attempt, setAttempt] = useState(0);
  const [response, setResponse] = useState<{ url: string; attempt: number; lookup: Lookup<T> }>();
  useEffect(() => {
    if (!url) return;
    const request = new AbortController();

    async function load(endpoint: string) {
      try {
        const result = await fetch(endpoint, { signal: request.signal });
        const lookup: Lookup<T> = result.ok
          ? { status: 'ready', data: await result.json() as T }
          : { status: result.status === 404 ? 'missing' : 'error' };
        if (!request.signal.aborted) setResponse({ url: endpoint, attempt, lookup });
      } catch {
        if (!request.signal.aborted) setResponse({ url: endpoint, attempt, lookup: { status: 'error' } });
      }
    }
    void load(url);
    return () => request.abort();
  }, [url, attempt]);

  let lookup: Lookup<T> = { status: 'idle' };
  if (url) {
    lookup = response?.url === url && response.attempt === attempt ? response.lookup : { status: 'loading' };
  }
  return { ...lookup, retry: () => setAttempt((previous) => previous + 1) };
}

export function InstrumentDescription({ instrument }: { instrument: Instrument }) {
  return (
    <>
      <strong>{instrument.symbol}</strong> <span>{instrument.name}</span>
      <span className="instrument-category">
        {[instrument.type === 'STOCK' ? '주식' : 'ETF', instrument.exchange, instrument.classification]
          .filter(Boolean).join(' · ')}
      </span>
    </>
  );
}
