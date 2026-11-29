import React, { useEffect, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import AnalysisDemo from './AnalysisDemo';
import './styles.css';

const menus = [
  ['/', '대시보드'],
  ['/market', '시장·종목'],
  ['/watchlist', '관심 종목'],
  ['/analysis', '포트폴리오 분석'],
  ['/portfolios', '내 포트폴리오'],
  ['/alerts', '알림'],
  ['/settings', '설정'],
];

const symbols = new Map([
  ['NVDA', 'NVIDIA · 미국 주식'],
  ['SPY', 'SPDR S&P 500 ETF Trust · 미국 ETF'],
]);

function Card({ title, children }) {
  return (
    <section className="panel">
      <h2>{title}</h2>
      {children}
    </section>
  );
}

function Action({ to, children }) {
  return <a className="action" href={'#' + to}>{children}</a>;
}

function Dashboard() {
  return (
    <>
      <section className="hero">
        <h2>종목을 살펴보고 투자 조합을 검토하세요</h2>
        <p>관심 있는 종목에서 출발해 분석 조건을 확인하고, 투자 계획과 보유 자산 관리 화면까지 탐색할 수 있습니다.</p>
        <Action to="/market">시장·종목 둘러보기</Action>
      </section>
      <div className="cards">
        <Card title="시장">
          <p>시세 연결 전입니다.</p>
          <a href="#/market">예시 종목 보기</a>
        </Card>
        <Card title="자산">
          <p>표시할 보유 자산이 없습니다.</p>
          <a href="#/portfolios">내 포트폴리오 보기</a>
        </Card>
        <Card title="알림">
          <p>표시할 알림이 없습니다.</p>
          <a href="#/alerts">알림 보기</a>
        </Card>
      </div>
    </>
  );
}

function Market() {
  return (
    <Card title="예시 종목">
      <p>미국 주식과 ETF의 상세 화면을 탐색할 수 있습니다.</p>
      <ul className="symbol-list">
        {Array.from(symbols, ([symbol, name]) => (
          <li key={symbol}>
            <a href={'#/market/detail?symbol=' + symbol}>
              <strong>{symbol}</strong> <span>{name}</span>
            </a>
          </li>
        ))}
      </ul>
    </Card>
  );
}

function MarketDetail({ symbol }) {
  if (!symbol) {
    return <Card title="종목 정보를 찾을 수 없습니다"><Action to="/market">종목 목록으로 돌아가기</Action></Card>;
  }

  return (
    <Card title={symbols.get(symbol)}>
      <p>예시 종목입니다. 시세와 차트는 연결 전입니다.</p>
      <Action to={'/analysis?symbol=' + symbol}>분석 대상으로 선택</Action>
      <a className="secondary" href="#/market">종목 목록</a>
    </Card>
  );
}

function Analysis({ symbol }) {
  const comparePath = symbol ? '/analysis/compare?symbol=' + symbol : '/analysis/compare';

  return (
    <Card title="분석 대상 및 조건">
      <dl>
        <div><dt>분석 대상</dt><dd>{symbol ? symbol + ' · 예시 종목' : '선택한 종목이 없습니다.'}</dd></div>
        <div><dt>분석 기간</dt><dd>설정 기능 연결 전</dd></div>
        <div><dt>위험 목표 및 비중</dt><dd>설정 기능 연결 전</dd></div>
      </dl>
      <div className="actions">
        <Action to={comparePath}>투자 성향별 비교 화면 보기</Action>
        <a href="#/market">종목 선택</a>
        <a href="#/analysis/demo">합성 분석 예제</a>
      </div>
    </Card>
  );
}

function Compare({ symbol }) {
  return (
    <>
      <p className="intro">{symbol && symbol + ' · '}비교 화면 예시입니다. 추천 조합과 성과 지표는 분석 기능 연결 후 표시됩니다.</p>
      <div className="cards">
        <Card title="수익 추구형"><p>수익성을 우선해 검토하는 조합입니다.</p></Card>
        <Card title="균형형"><p>수익성과 하락 방어력을 함께 검토하는 조합입니다.</p></Card>
        <Card title="안정 추구형"><p>하락 위험 감소를 우선해 검토하는 조합입니다.</p></Card>
      </div>
      <div className="actions">
        <Action to="/portfolios/plan">투자 계획 저장 화면 보기</Action>
        <a href={symbol ? '#/analysis?symbol=' + symbol : '#/analysis'}>분석 조건으로 돌아가기</a>
      </div>
    </>
  );
}

const screens = {
  '/': ['대시보드', Dashboard],
  '/market': ['시장·종목', Market],
  '/market/detail': ['종목 상세', MarketDetail],
  '/watchlist': ['관심 종목', () => (
    <Card title="표시할 관심 종목이 없습니다">
      <Action to="/market">종목 둘러보기</Action>
    </Card>
  )],
  '/analysis': ['포트폴리오 분석', Analysis],
  '/analysis/compare': ['투자 성향별 추천 비교', Compare],
  '/analysis/demo': ['QuantPilot 분석 예제', AnalysisDemo],
  '/portfolios': ['내 포트폴리오', () => (
    <div className="cards">
      <Card title="투자 계획">
        <p>저장된 투자 계획이 없습니다.</p>
        <a href="#/portfolios/plan">투자 계획 저장 화면 보기</a>
      </Card>
      <Card title="실제 투자">
        <p>등록된 실제 보유 자산이 없습니다.</p>
        <a href="#/portfolios/holdings">보유 자산 등록 화면 보기</a>
      </Card>
      <Card title="성과·비중 관리">
        <p>표시할 성과와 목표 비중이 없습니다.</p>
        <a href="#/portfolios/management">성과·리밸런싱 화면 보기</a>
      </Card>
    </div>
  )],
  '/portfolios/plan': ['투자 계획 저장', () => (
    <Card title="저장할 투자 계획">
      <p>저장 기능은 연결 전입니다. 등록 화면에서 실제 투자 관리의 다음 단계를 볼 수 있습니다.</p>
      <Action to="/portfolios/holdings">보유 자산 등록 화면 보기</Action>
    </Card>
  )],
  '/portfolios/holdings': ['실제 보유 자산 등록', () => (
    <Card title="등록할 보유 자산">
      <p>등록 기능은 연결 전입니다. 보유 수량과 매입 가격을 입력하는 단계입니다.</p>
      <Action to="/portfolios/management">성과·비중·리밸런싱 화면 보기</Action>
    </Card>
  )],
  '/portfolios/management': ['성과·비중·리밸런싱', () => (
    <>
      <div className="cards">
        <Card title="성과"><p>보유 자산의 기간별 수익률을 확인하는 영역입니다.</p></Card>
        <Card title="비중"><p>현재 비중과 목표 비중을 비교하는 영역입니다.</p></Card>
        <Card title="리밸런싱"><p>목표 비중을 유지하기 위한 조정 결과를 확인하는 영역입니다.</p></Card>
      </div>
      <p>보유 자산과 성과 데이터는 연결 전입니다.</p>
      <Action to="/portfolios">내 포트폴리오 돌아가기</Action>
    </>
  )],
  '/alerts': ['알림', () => <Card title="표시할 알림이 없습니다"><p>목표 비중 이탈 알림은 연결 전입니다.</p></Card>],
  '/settings': ['설정', () => <Card title="환경 설정"><p>계정과 알림 설정은 연결 전입니다.</p></Card>],
};

function NotFound() {
  return <Card title="주소를 확인하세요"><Action to="/">대시보드로 돌아가기</Action></Card>;
}

function App() {
  const [location, setLocation] = useState(() => window.location.hash.slice(1));
  const heading = useRef(null);
  const previousLocation = useRef(location);
  const [route, query] = location.split('?', 2);
  const path = route || '/';
  const symbolParam = new URLSearchParams(query).get('symbol');
  const symbol = symbols.has(symbolParam) ? symbolParam : null;
  const [title, Screen] = Object.hasOwn(screens, path) ? screens[path] : ['페이지를 찾을 수 없습니다', NotFound];

  useEffect(() => {
    function syncLocation() {
      setLocation(window.location.hash.slice(1));
    }
    window.addEventListener('hashchange', syncLocation);
    return () => window.removeEventListener('hashchange', syncLocation);
  }, []);

  useEffect(() => {
    document.title = path === '/' ? 'QuantPilot' : title + ' | QuantPilot';
    if (location !== previousLocation.current) {
      heading.current.focus({ preventScroll: true });
      window.scrollTo(0, 0);
      previousLocation.current = location;
    }
  }, [location, path, title]);

  return (
    <div className="layout">
      <a className="skip" href="#main" onClick={(event) => {
        event.preventDefault();
        heading.current.focus();
      }}>본문으로 건너뛰기</a>
      <header className="sidebar">
        <a className="brand" href="#/">Quant<span>Pilot</span></a>
        <nav aria-label="주 메뉴">
          {menus.map(([to, label]) => {
            const current = path === to ? 'page' : path.startsWith(to + '/') ? 'location' : undefined;
            return <a key={to} href={'#' + to} aria-current={current}>{label}</a>;
          })}
        </nav>
      </header>
      <main className="workspace" id="main" aria-labelledby="page-title">
        <h1 id="page-title" tabIndex={-1} ref={heading}>{title}</h1>
        <Screen key={path} symbol={symbol} />
      </main>
    </div>
  );
}

createRoot(document.getElementById('root')).render(<App />);
