import type { ComponentType } from 'react';
import { MAX_ANALYSIS_SYMBOLS, parseSymbol, type InstrumentSymbol, type SymbolProps } from './market';
import { Analysis, Compare } from './screens/Analysis';
import AnalysisDemo from './screens/AnalysisDemo';
import { Dashboard } from './screens/Dashboard';
import { Market, MarketDetail, Watchlist } from './screens/Market';
import { Alerts, NotFound, Settings } from './screens/OtherScreens';
import { Holdings, InvestmentPlan, PortfolioManagement, Portfolios } from './screens/Portfolios';

type ScreenDefinition = { title: string; Screen: ComponentType<SymbolProps> };

const screens = {
  '/': { title: '대시보드', Screen: Dashboard },
  '/market': { title: '시장·종목', Screen: Market },
  '/market/detail': { title: '종목 상세', Screen: MarketDetail },
  '/watchlist': { title: '관심 종목', Screen: Watchlist },
  '/analysis': { title: '포트폴리오 분석', Screen: Analysis },
  '/analysis/compare': { title: '투자 성향별 추천 비교', Screen: Compare },
  '/analysis/demo': { title: 'QuantPilot 분석 예제', Screen: AnalysisDemo },
  '/portfolios': { title: '내 포트폴리오', Screen: Portfolios },
  '/portfolios/plan': { title: '투자 계획 저장', Screen: InvestmentPlan },
  '/portfolios/holdings': { title: '실제 보유 자산 등록', Screen: Holdings },
  '/portfolios/management': { title: '성과·비중·리밸런싱', Screen: PortfolioManagement },
  '/alerts': { title: '알림', Screen: Alerts },
  '/settings': { title: '설정', Screen: Settings },
} satisfies Record<string, ScreenDefinition>;

type RoutePath = keyof typeof screens;
type SelectionPath = '/market' | '/analysis' | '/analysis/compare';
export type RouteDestination = RoutePath | `${SelectionPath}?${string}` | `/market/detail?symbol=${string}`;

export function selectionPath(path: SelectionPath, symbols: readonly InstrumentSymbol[]): RouteDestination {
  if (symbols.length === 0) return path;
  const parameter = path === '/market' ? 'selected' : 'symbol';
  const query = symbols.map((symbol) => `${parameter}=${symbol}`).join('&');
  return `${path}?${query}`;
}

export function marketDetailPath(symbol: InstrumentSymbol, selected: readonly InstrumentSymbol[]): RouteDestination {
  const query = selected.map((item) => `&selected=${item}`).join('');
  return `/market/detail?symbol=${symbol}${query}`;
}

const menuPaths = ['/', '/market', '/watchlist', '/analysis', '/portfolios', '/alerts', '/settings'] satisfies RoutePath[];
export const menus = menuPaths.map((path) => ({ path, label: screens[path].title }));

function isRoutePath(path: string): path is RoutePath {
  return Object.hasOwn(screens, path);
}

export function resolveLocation(location: string) {
  const [route, query] = location.split('?', 2);
  const path = route || '/';
  const params = new URLSearchParams(query);
  const symbol = parseSymbol(params.get('symbol'));
  const isAnalysis = path === '/analysis' || path === '/analysis/compare';
  const isMarket = path === '/market' || path === '/market/detail';
  const selectedSymbols = new Set<InstrumentSymbol>();
  if (isAnalysis || isMarket) {
    for (const value of params.getAll(isAnalysis ? 'symbol' : 'selected')) {
      const selected = parseSymbol(value);
      if (selected && selectedSymbols.size < MAX_ANALYSIS_SYMBOLS) selectedSymbols.add(selected);
    }
  }
  const screen = isRoutePath(path) ? screens[path] : { title: '페이지를 찾을 수 없습니다', Screen: NotFound };

  return { path, symbol, selectedSymbols: [...selectedSymbols], ...screen };
}
