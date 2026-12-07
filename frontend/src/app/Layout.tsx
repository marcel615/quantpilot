import type { ReactNode, RefObject } from 'react';
import type { InstrumentSymbol } from '../shared/symbols';
import { selectionPath } from '../shared/navigation';
import { menus } from './routes';

type LayoutProps = {
  path: string;
  title: string;
  heading: RefObject<HTMLHeadingElement | null>;
  children: ReactNode;
  selectedSymbols: readonly InstrumentSymbol[];
};

export function Layout({ path, title, heading, children, selectedSymbols }: LayoutProps) {
  return (
    <div className="layout">
      <a
        className="skip"
        href="#main"
        onClick={(event) => {
          event.preventDefault();
          heading.current?.focus();
        }}
      >
        본문으로 건너뛰기
      </a>
      <header className="sidebar">
        <a className="brand" href="#/">
          Quant<span>Pilot</span>
        </a>
        <nav aria-label="주 메뉴">
          {menus.map(({ path: to, label }) => {
            const current =
              path === to ? 'page' : path.startsWith(to + '/') ? 'location' : undefined;
            const destination =
              to === '/market' || to === '/analysis' ? selectionPath(to, selectedSymbols) : to;
            return (
              <a key={to} href={'#' + destination} aria-current={current}>
                {label}
              </a>
            );
          })}
        </nav>
      </header>
      <main className="workspace" id="main" aria-labelledby="page-title">
        <h1 id="page-title" tabIndex={-1} ref={heading}>
          {title}
        </h1>
        {children}
      </main>
    </div>
  );
}
