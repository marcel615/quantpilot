import { useEffect, useRef, useState } from 'react';
import { Layout } from './Layout';
import { isInstrumentList, selectionUrl, useMarketLookup } from '../features/market/index';
import { resolveLocation } from './routes';

export function App() {
  const [location, setLocation] = useState(() => window.location.hash.slice(1));
  const heading = useRef<HTMLHeadingElement>(null);
  const previousLocation = useRef(location);
  const {
    path,
    symbol,
    selectedSymbols: requestedSymbols,
    title,
    Screen,
  } = resolveLocation(location);
  const selection = useMarketLookup(selectionUrl(requestedSymbols), isInstrumentList);
  const selectedSymbols =
    selection.status === 'ready'
      ? selection.data.map((instrument) => instrument.symbol)
      : requestedSymbols;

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
      heading.current?.focus({ preventScroll: true });
      window.scrollTo(0, 0);
      previousLocation.current = location;
    }
  }, [location, path, title]);

  // Preserve the current form when switching between analysis and recommendations.
  const comparing = path === '/analysis/compare';
  return (
    <Layout path={path} title={title} heading={heading} selectedSymbols={selectedSymbols}>
      {selection.status === 'error' && (
        <p role="status">선택 종목을 확인할 수 없습니다. 링크의 선택을 유지합니다.</p>
      )}
      <Screen
        key={comparing ? '/analysis' : path === '/analysis/backtest' ? location : path}
        comparing={comparing}
        symbol={symbol}
        selectedSymbols={selectedSymbols}
      />
    </Layout>
  );
}
