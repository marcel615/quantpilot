import { useState } from 'react';
import { MAX_ANALYSIS_SYMBOLS } from '../shared/symbols';
import { Action, Card } from '../shared/Panel';
import {
  MARKET_PAGE_SIZE,
  InstrumentDescription,
  marketSearchUrl,
  isSearchResult,
  useMarketLookup,
  type SymbolProps,
} from '../features/market/index';
import { selectionPath } from '../shared/navigation';
import { AnalysisConditions } from '../features/analysis/AnalysisConditions';

export function Analysis({ selectedSymbols }: SymbolProps) {
  const [input, setInput] = useState('');
  const [query, setQuery] = useState('');
  const [offset, setOffset] = useState(0);
  const result = useMarketLookup(
    query ? marketSearchUrl(query, '', '', offset) : null,
    isSearchResult,
  );

  return (
    <Card title="분석 대상 및 조건">
      <form
        className="market-search"
        onSubmit={(event) => {
          event.preventDefault();
          setOffset(0);
          setQuery(input.trim());
        }}
      >
        <label>
          종목명 또는 티커
          <input
            type="search"
            value={input}
            maxLength={80}
            onChange={(event) => setInput(event.target.value)}
          />
        </label>
        <button type="submit" className="action">
          검색
        </button>
      </form>
      {result.status === 'loading' && <p role="status">종목을 검색하는 중입니다.</p>}
      {result.status === 'error' && (
        <div role="alert">
          <p>종목 검색에 실패했습니다.</p>
          <button type="button" className="secondary" onClick={result.retry}>
            다시 시도
          </button>
        </div>
      )}
      {result.status === 'ready' &&
        (result.data.instruments.length === 0 ? (
          <p role="status">일치하는 종목이 없습니다.</p>
        ) : (
          <>
            <ul className="analysis-symbols" aria-label="종목 검색 결과">
              {result.data.instruments.map((instrument) => (
                <li key={instrument.symbol}>
                  <span>
                    <InstrumentDescription instrument={instrument} />
                  </span>
                  {selectedSymbols.includes(instrument.symbol) ? (
                    <span>추가됨</span>
                  ) : selectedSymbols.length >= MAX_ANALYSIS_SYMBOLS ? (
                    <span>선택 한도 도달</span>
                  ) : (
                    <a
                      href={
                        '#' + selectionPath('/analysis', [...selectedSymbols, instrument.symbol])
                      }
                      aria-label={instrument.symbol + ' 추가'}
                    >
                      추가
                    </a>
                  )}
                </li>
              ))}
            </ul>
            <div className="actions">
              {offset > 0 && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setOffset(Math.max(0, offset - MARKET_PAGE_SIZE))}
                >
                  이전
                </button>
              )}
              {result.data.nextOffset !== null && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setOffset(result.data.nextOffset ?? 0)}
                >
                  다음
                </button>
              )}
            </div>
          </>
        ))}
      <dl>
        <div>
          <dt>분석 대상</dt>
          <dd>
            {selectedSymbols.length === 0 ? (
              '선택한 종목이 없습니다.'
            ) : (
              <ul className="analysis-symbols" aria-label="선택한 분석 대상">
                {selectedSymbols.map((symbol) => (
                  <li key={symbol}>
                    <span>{symbol}</span>
                    <a
                      href={
                        '#' +
                        selectionPath(
                          '/analysis',
                          selectedSymbols.filter((item) => item !== symbol),
                        )
                      }
                      aria-label={symbol + ' 제거'}
                    >
                      제거
                    </a>
                  </li>
                ))}
              </ul>
            )}
          </dd>
        </div>
      </dl>
      <AnalysisConditions selectedSymbols={selectedSymbols} />
      <div className="actions">
        <Action to={selectionPath('/analysis/compare', selectedSymbols)}>
          투자 성향별 비교 화면 보기
        </Action>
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
      <p className="intro">
        비교 화면 예시입니다. 추천 조합과 성과 지표는 분석 기능 연결 후 표시됩니다.
      </p>
      <div className="cards">
        <Card title="수익 추구형">
          <p>수익성을 우선해 검토하는 조합입니다.</p>
        </Card>
        <Card title="균형형">
          <p>수익성과 하락 방어력을 함께 검토하는 조합입니다.</p>
        </Card>
        <Card title="안정 추구형">
          <p>하락 위험 감소를 우선해 검토하는 조합입니다.</p>
        </Card>
      </div>
      <div className="actions">
        <Action to="/portfolios/plan">투자 계획 저장 화면 보기</Action>
        <a href={'#' + selectionPath('/analysis', selectedSymbols)}>분석 조건으로 돌아가기</a>
      </div>
    </>
  );
}
