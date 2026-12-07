import { isRecord, isArrayOf, isString } from '../../shared/json';
import { parseSymbol, type InstrumentSymbol } from '../../shared/symbols';
import type { Instrument, SearchResult } from './types';

const instrumentsUrl = '/api/market/instruments';

export function marketSearchUrl(query: string, type = '', classification = '', offset = 0) {
  const params = new URLSearchParams({ q: query, type, classification, offset: String(offset) });
  return instrumentsUrl + '?' + params;
}

export function instrumentUrl(symbol: InstrumentSymbol) {
  return instrumentsUrl + '/' + encodeURIComponent(symbol);
}

export function selectionUrl(symbols: readonly InstrumentSymbol[]) {
  return symbols.length === 0
    ? null
    : instrumentsUrl + '/selection?' + new URLSearchParams({ symbols: symbols.join(',') });
}

export function isInstrument(value: unknown): value is Instrument {
  return (
    isRecord(value) &&
    typeof value.symbol === 'string' &&
    parseSymbol(value.symbol) !== null &&
    typeof value.name === 'string' &&
    (value.type === 'STOCK' || value.type === 'ETF') &&
    typeof value.exchange === 'string' &&
    typeof value.sector === 'string' &&
    typeof value.classification === 'string' &&
    typeof value.tradingViewSymbol === 'string'
  );
}

export function isInstrumentList(value: unknown): value is Instrument[] {
  return isArrayOf(value, isInstrument);
}

function isOffset(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

export function isSearchResult(value: unknown): value is SearchResult {
  return (
    isRecord(value) &&
    isInstrumentList(value.instruments) &&
    isArrayOf(value.classifications, isString) &&
    isOffset(value.total) &&
    (value.nextOffset === null || isOffset(value.nextOffset))
  );
}
