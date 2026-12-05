import { useState } from 'react';
import { Action, Card } from '../components/Panel';
import { exampleSymbols, type ExampleSymbol, type SymbolProps } from '../exampleSymbols';
import { selectionPath } from '../routes';

export function Analysis({ selectedSymbols }: SymbolProps) {
  const [query, setQuery] = useState('');
  const term = query.trim().toLowerCase();
  const matches = (Object.keys(exampleSymbols) as ExampleSymbol[]).filter((symbol) =>
    symbol.toLowerCase().includes(term) || exampleSymbols[symbol].toLowerCase().includes(term),
  );

  return (
    <Card title="분석 대상 및 조건">
      <div className="analysis-lookup">
        <label htmlFor="analysis-symbol-search">예시 종목 검색</label>
        <input
          id="analysis-symbol-search"
          type="search"
          placeholder="티커 또는 종목명"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>
      {matches.length === 0 ? (
        <p role="status">일치하는 예시 종목이 없습니다.</p>
      ) : (
        <ul className="analysis-symbols" aria-label="예시 종목 검색 결과">
          {matches.map((symbol) => (
            <li key={symbol}>
              <span><strong>{symbol}</strong> · {exampleSymbols[symbol]}</span>
              {selectedSymbols.includes(symbol) ? <span>추가됨</span> : (
                <a href={'#' + selectionPath('/analysis', [...selectedSymbols, symbol])} aria-label={symbol + ' 추가'}>추가</a>
              )}
            </li>
          ))}
        </ul>
      )}
      <dl>
        <div>
          <dt>분석 대상</dt>
          <dd>{selectedSymbols.length === 0 ? '선택한 종목이 없습니다.' : (
            <ul className="analysis-symbols" aria-label="선택한 분석 대상">
              {selectedSymbols.map((symbol) => (
                <li key={symbol}>
                  <span>{symbol}</span>
                  <a
                    href={'#' + selectionPath('/analysis', selectedSymbols.filter((item) => item !== symbol))}
                    aria-label={symbol + ' 제거'}
                  >제거</a>
                </li>
              ))}
            </ul>
          )}</dd>
        </div>
        <div><dt>분석 기간</dt><dd>설정 기능 연결 전</dd></div>
        <div><dt>위험 목표 및 비중</dt><dd>설정 기능 연결 전</dd></div>
      </dl>
      <div className="actions">
        <Action to={selectionPath('/analysis/compare', selectedSymbols)}>투자 성향별 비교 화면 보기</Action>
        <a href={'#' + selectionPath('/market', selectedSymbols)}>종목 목록</a>
        <a href="#/analysis/demo">합성 분석 예제</a>
      </div>
    </Card>
  );
}

export function Compare({ selectedSymbols }: SymbolProps) {
  return (
    <>
      {selectedSymbols.length > 0 && <p>분석 대상 {selectedSymbols.join(', ')}</p>}
      <p className="intro">비교 화면 예시입니다. 추천 조합과 성과 지표는 분석 기능 연결 후 표시됩니다.</p>
      <div className="cards">
        <Card title="수익 추구형"><p>수익성을 우선해 검토하는 조합입니다.</p></Card>
        <Card title="균형형"><p>수익성과 하락 방어력을 함께 검토하는 조합입니다.</p></Card>
        <Card title="안정 추구형"><p>하락 위험 감소를 우선해 검토하는 조합입니다.</p></Card>
      </div>
      <div className="actions">
        <Action to="/portfolios/plan">투자 계획 저장 화면 보기</Action>
        <a href={'#' + selectionPath('/analysis', selectedSymbols)}>분석 조건으로 돌아가기</a>
      </div>
    </>
  );
}
