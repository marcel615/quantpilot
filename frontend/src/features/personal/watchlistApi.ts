import { isArrayOf, isRecord, isString } from '../../shared/json';
import { isInstrument } from '../market/index';
import type { Instrument } from '../market/types';
import { call, callForNothing } from './client';

export type WatchlistItem = Instrument & { addedAt: string };

export function isWatchlistItem(value: unknown): value is WatchlistItem {
  return isRecord(value) && isString(value.addedAt) && isInstrument(value);
}

export function isWatchlist(value: unknown): value is { items: WatchlistItem[] } {
  return isRecord(value) && isArrayOf(value.items, isWatchlistItem);
}

export const listWatchlist = (signal: AbortSignal) =>
  call('GET', '/api/watchlist', undefined, isWatchlist, signal);

export const addToWatchlist = (symbol: string, signal: AbortSignal) =>
  call('POST', '/api/watchlist', { symbol }, isWatchlistItem, signal);

export const removeFromWatchlist = (symbol: string, signal: AbortSignal) =>
  callForNothing('DELETE', '/api/watchlist/' + encodeURIComponent(symbol), signal);
