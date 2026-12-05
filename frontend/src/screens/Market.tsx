import { Action, Card } from '../components/Panel';
import { exampleSymbols, type ExampleSymbol, type SymbolProps } from '../exampleSymbols';
import { marketDetailPath, selectionPath } from '../routes';

export function Market({ selectedSymbols }: SymbolProps) {
  return (
    <Card title="예시 종목">
      <p>미국 주식과 ETF의 상세 화면을 탐색할 수 있습니다.</p>
      <ul className="symbol-list">
        {(Object.keys(exampleSymbols) as ExampleSymbol[]).map((symbol) => (
          <li key={symbol}>
            <a href={'#' + marketDetailPath(symbol, selectedSymbols)}>
              <strong>{symbol}</strong> <span>{exampleSymbols[symbol]}</span>
            </a>
          </li>
        ))}
      </ul>
    </Card>
  );
}

export function MarketDetail({ symbol, selectedSymbols }: SymbolProps) {
  const marketPath = selectionPath('/market', selectedSymbols);
  if (!symbol) {
    return <Card title="종목 정보를 찾을 수 없습니다"><Action to={marketPath}>종목 목록으로 돌아가기</Action></Card>;
  }

  const isSelected = selectedSymbols.includes(symbol);
  const nextSelection = isSelected ? selectedSymbols : [...selectedSymbols, symbol];
  return (
    <Card title={exampleSymbols[symbol]}>
      <p>예시 종목입니다. 시세와 차트는 연결 전입니다.</p>
      <Action to={selectionPath('/analysis', nextSelection)}>
        {isSelected ? '분석 대상 보기' : '분석 대상에 추가'}
      </Action>
      <a className="secondary" href={'#' + marketPath}>종목 목록</a>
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
