import { useEffect, useRef, useState } from 'react';
import { Layout } from './components/Layout';
import { resolveLocation } from './routes';

export function App() {
  const [location, setLocation] = useState(() => window.location.hash.slice(1));
  const heading = useRef<HTMLHeadingElement>(null);
  const previousLocation = useRef(location);
  const { path, symbol, selectedSymbols, title, Screen } = resolveLocation(location);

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

  return (
    <Layout path={path} title={title} heading={heading} selectedSymbols={selectedSymbols}>
      <Screen key={path} symbol={symbol} selectedSymbols={selectedSymbols} />
    </Layout>
  );
}
