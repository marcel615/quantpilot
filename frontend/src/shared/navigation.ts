import type { InstrumentSymbol } from './symbols';

export type RoutePath =
  | '/'
  | '/market'
  | '/market/detail'
  | '/watchlist'
  | '/analysis'
  | '/analysis/compare'
  | '/analysis/demo'
  | '/analysis/backtest'
  | '/portfolios'
  | '/portfolios/plan'
  | '/portfolios/holdings'
  | '/portfolios/management'
  | '/portfolios/rebalancing'
  | '/portfolios/history'
  | '/portfolios/reanalysis'
  | '/alerts'
  | '/settings'
  | '/settings/account'
  | '/signup'
  | '/login'
  | '/password-reset';
type SelectionPath = '/market' | '/analysis' | '/analysis/compare';
type EditablePath =
  '/portfolios/plan' | '/portfolios/holdings' | '/portfolios/history' | '/portfolios/reanalysis';
export type RouteDestination =
  | RoutePath
  | `${SelectionPath}?${string}`
  | `${EditablePath}?${string}`
  | `/market/detail?symbol=${string}`;

export function selectionPath(
  path: SelectionPath,
  symbols: readonly InstrumentSymbol[],
): RouteDestination {
  if (symbols.length === 0) return path;
  const parameter = path === '/market' ? 'selected' : 'symbol';
  const query = symbols.map((symbol) => `${parameter}=${symbol}`).join('&');
  return `${path}?${query}`;
}

export function marketDetailPath(
  symbol: InstrumentSymbol,
  selected: readonly InstrumentSymbol[],
): RouteDestination {
  const query = selected.map((item) => `&selected=${item}`).join('');
  return `/market/detail?symbol=${symbol}${query}`;
}
