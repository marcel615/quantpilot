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

export function Analysis({
  selectedSymbols,
  comparing = false,
}: SymbolProps & { comparing?: boolean }) {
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
      <AnalysisConditions selectedSymbols={selectedSymbols} comparing={comparing} />
      <div className="actions">
        {comparing ? (
          <>
            <a href={'#' + selectionPath('/analysis', selectedSymbols)}>분석 조건으로 돌아가기</a>
            <Action to="/portfolios/plan">투자 계획 저장 화면 보기</Action>
          </>
        ) : (
          <Action to={selectionPath('/analysis/compare', selectedSymbols)}>
            투자 성향별 비교 화면 보기
          </Action>
        )}
        <a href={'#' + selectionPath('/market', selectedSymbols)}>종목 목록</a>
        <Action to="/analysis/backtest">포트폴리오 백테스트</Action>
        <a href="#/analysis/demo">합성 분석 예제</a>
      </div>
    </Card>
  );
}
