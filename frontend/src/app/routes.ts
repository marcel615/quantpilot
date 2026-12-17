import type { ComponentType } from 'react';
import { MAX_ANALYSIS_SYMBOLS, parseSymbol, type InstrumentSymbol } from '../shared/symbols';
import type { RoutePath } from '../shared/navigation';
import type { SymbolProps } from '../features/market/index';
import { Analysis } from '../pages/Analysis';
import AnalysisDemo from '../features/analysis/AnalysisDemo';
import Backtest from '../features/analysis/Backtest';
import Rebalancing from '../features/personal/Rebalancing';
import DriftAlerts from '../features/personal/DriftAlerts';
import { Account, Login, PasswordReset, SignUp } from '../features/auth/index';
import { Dashboard } from '../pages/Dashboard';
import { Market, MarketDetail, Watchlist } from '../pages/Market';
import { NotFound, Settings } from '../pages/OtherScreens';
import {
  Holdings,
  InvestmentPlan,
  PortfolioHistory,
  PortfolioManagement,
  Portfolios,
  Reanalysis,
} from '../pages/Portfolios';

type ScreenDefinition = { title: string; Screen: ComponentType<SymbolProps> };

const screens = {
  '/': { title: '대시보드', Screen: Dashboard },
  '/market': { title: '시장·종목', Screen: Market },
  '/market/detail': { title: '종목 상세', Screen: MarketDetail },
  '/watchlist': { title: '관심 종목', Screen: Watchlist },
  '/analysis': { title: '포트폴리오 분석', Screen: Analysis },
  '/analysis/compare': { title: '투자 성향별 추천 비교', Screen: Analysis },
  '/analysis/demo': { title: 'QuantPilot 분석 예제', Screen: AnalysisDemo },
  '/analysis/backtest': { title: '포트폴리오 백테스트', Screen: Backtest },
  '/portfolios': { title: '내 포트폴리오', Screen: Portfolios },
  '/portfolios/plan': { title: '투자 계획 저장', Screen: InvestmentPlan },
  '/portfolios/holdings': { title: '실제 보유 자산 등록', Screen: Holdings },
  '/portfolios/management': { title: '성과·비중 관리', Screen: PortfolioManagement },
  '/portfolios/rebalancing': { title: '포트폴리오 리밸런싱', Screen: Rebalancing },
  '/portfolios/history': { title: '포트폴리오 변경 이력', Screen: PortfolioHistory },
  '/portfolios/reanalysis': { title: '투자 계획 재분석', Screen: Reanalysis },
  '/alerts': { title: '알림', Screen: DriftAlerts },
  '/settings': { title: '설정', Screen: Settings },
  '/settings/account': { title: '계정 관리', Screen: Account },
  '/signup': { title: '회원가입', Screen: SignUp },
  '/login': { title: '로그인', Screen: Login },
  '/password-reset': { title: '비밀번호 재설정', Screen: PasswordReset },
} satisfies Record<RoutePath, ScreenDefinition>;

const menuPaths = [
  '/',
  '/market',
  '/watchlist',
  '/analysis',
  '/portfolios',
  '/alerts',
  '/settings',
] satisfies RoutePath[];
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
  const screen = isRoutePath(path)
    ? screens[path]
    : { title: '페이지를 찾을 수 없습니다', Screen: NotFound };

  return { path, symbol, selectedSymbols: [...selectedSymbols], ...screen };
}
