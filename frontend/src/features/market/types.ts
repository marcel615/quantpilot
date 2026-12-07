import type { InstrumentSymbol } from '../../shared/symbols';

export const MARKET_PAGE_SIZE = 24;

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
