import { Action, Card } from '../components/Panel';
import { exampleSymbols, type SymbolProps } from '../exampleSymbols';

export function Market() {
  return (
    <Card title="예시 종목">
      <p>미국 주식과 ETF의 상세 화면을 탐색할 수 있습니다.</p>
      <ul className="symbol-list">
        {Object.entries(exampleSymbols).map(([symbol, name]) => (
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

export function MarketDetail({ symbol }: SymbolProps) {
  if (!symbol) {
    return <Card title="종목 정보를 찾을 수 없습니다"><Action to="/market">종목 목록으로 돌아가기</Action></Card>;
  }

  return (
    <Card title={exampleSymbols[symbol]}>
      <p>예시 종목입니다. 시세와 차트는 연결 전입니다.</p>
      <Action to={`/analysis?symbol=${symbol}`}>분석 대상으로 선택</Action>
      <a className="secondary" href="#/market">종목 목록</a>
    </Card>
  );
}

export function Watchlist() {
  return (
    <Card title="표시할 관심 종목이 없습니다">
      <Action to="/market">종목 둘러보기</Action>
    </Card>
  );
}
