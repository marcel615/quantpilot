import { useState } from 'react';
import { MAX_ANALYSIS_SYMBOLS } from '../shared/symbols';
import { Action, Card } from '../shared/Panel';
import { TradingView } from '../features/market/TradingView';
import {
  MARKET_PAGE_SIZE,
  InstrumentDescription,
  isInstrument,
  instrumentUrl,
  marketSearchUrl,
  isSearchResult,
  useMarketLookup,
  type SymbolProps,
} from '../features/market/index';
import { marketDetailPath, selectionPath } from '../shared/navigation';
import { useWatchlist } from '../features/personal/useWatchlist';
import { WatchlistButton } from '../features/personal/WatchlistButton';
import WatchlistScreen from '../features/personal/Watchlist';

export function Market({ selectedSymbols }: SymbolProps) {
  const [input, setInput] = useState('');
  const [query, setQuery] = useState('');
  const [type, setType] = useState('');
  const [classification, setClassification] = useState('');
  const [offset, setOffset] = useState(0);
  const result = useMarketLookup(
    marketSearchUrl(query, type, classification, offset),
    isSearchResult,
  );
  // Keep the filter options visible while a new page or query is loading.
  const options = useMarketLookup(marketSearchUrl('', type), isSearchResult);
  const watchlist = useWatchlist();

  return (
    <>
      <Card title="미국 시장 지수">
        <TradingView title="나스닥·NYSE·VIX 지수 차트" />
      </Card>
      <Card title="종목 탐색">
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
          <label>
            종목 유형
            <select
              value={type}
              onChange={(event) => {
                setType(event.target.value);
                setClassification('');
                setOffset(0);
              }}
            >
              <option value="">전체</option>
              <option value="STOCK">주식</option>
              <option value="ETF">ETF</option>
            </select>
          </label>
          <label>
            업종·ETF 분류
            <select
              value={classification}
              onChange={(event) => {
                setClassification(event.target.value);
                setOffset(0);
              }}
            >
              <option value="">전체</option>
              {options.status === 'ready' &&
                options.data.classifications.map((value) => (
                  <option value={value} key={value}>
                    {value}
                  </option>
                ))}
            </select>
          </label>
          <button type="submit" className="action">
            검색
          </button>
        </form>
        {result.status === 'loading' && <p role="status">종목을 불러오는 중입니다.</p>}
        {result.status === 'error' && (
          <div role="alert">
            <p>종목 목록을 불러오지 못했습니다.</p>
            <button
              type="button"
              className="secondary"
              onClick={() => {
                options.retry();
                result.retry();
              }}
            >
              다시 시도
            </button>
          </div>
        )}
        {result.status === 'ready' &&
          (result.data.instruments.length === 0 ? (
            <p role="status">일치하는 종목이 없습니다.</p>
          ) : (
            <>
              <p role="status">검색 결과 {result.data.total.toLocaleString('ko-KR')}건</p>
              <ul className="symbol-list">
                {result.data.instruments.map((instrument) => (
                  <li key={instrument.symbol}>
                    <a href={'#' + marketDetailPath(instrument.symbol, selectedSymbols)}>
                      <InstrumentDescription instrument={instrument} />
                    </a>
                    <WatchlistButton symbol={instrument.symbol} watchlist={watchlist} />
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
      </Card>
    </>
  );
}

export function MarketDetail({ symbol, selectedSymbols }: SymbolProps) {
  const marketPath = selectionPath('/market', selectedSymbols);
  const result = useMarketLookup(symbol ? instrumentUrl(symbol) : null, isInstrument);
  const watchlist = useWatchlist();
  if (result.status === 'idle' || result.status === 'missing') {
    return (
      <Card title="종목 정보를 찾을 수 없습니다">
        <Action to={marketPath}>종목 목록으로 돌아가기</Action>
      </Card>
    );
  }
  if (result.status === 'loading') {
    return (
      <Card title="종목 정보">
        <p role="status">종목 정보를 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (result.status !== 'ready') {
    return (
      <Card title="종목 정보">
        <p role="alert">종목 정보를 불러오지 못했습니다.</p>
        <button type="button" className="secondary" onClick={result.retry}>
          다시 시도
        </button>
        <Action to={marketPath}>종목 목록</Action>
      </Card>
    );
  }

  const instrument = result.data;
  const isSelected = selectedSymbols.includes(instrument.symbol);
  const nextSelection = isSelected ? selectedSymbols : [...selectedSymbols, instrument.symbol];
  return (
    <Card title={instrument.name}>
      <p>
        <InstrumentDescription instrument={instrument} />
      </p>
      <div className="actions">
        {isSelected || selectedSymbols.length < MAX_ANALYSIS_SYMBOLS ? (
          <Action to={selectionPath('/analysis', nextSelection)}>
            {isSelected ? '분석 대상 보기' : '분석 대상에 추가'}
          </Action>
        ) : (
          <span>분석 대상은 40종목까지 선택할 수 있습니다.</span>
        )}
        {isSelected && (
          <a
            className="secondary"
            href={
              '#' +
              marketDetailPath(
                instrument.symbol,
                selectedSymbols.filter((selected) => selected !== instrument.symbol),
              )
            }
          >
            분석 대상에서 제거
          </a>
        )}
        <WatchlistButton symbol={instrument.symbol} watchlist={watchlist} />
        <a className="secondary" href={'#' + marketPath}>
          종목 목록
        </a>
      </div>
      <TradingView
        key={instrument.tradingViewSymbol}
        symbol={instrument.tradingViewSymbol}
        title={instrument.symbol + ' 시세·등락률·거래량 차트'}
      />
    </Card>
  );
}

export function Watchlist() {
  return <WatchlistScreen />;
}
