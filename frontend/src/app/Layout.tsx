import type { ReactNode, RefObject } from 'react';
import type { InstrumentSymbol } from '../shared/symbols';
import { selectionPath } from '../shared/navigation';
import { useAuth } from '../features/auth/index';
import { menus } from './routes';

type LayoutProps = {
  path: string;
  title: string;
  heading: RefObject<HTMLHeadingElement | null>;
  children: ReactNode;
  selectedSymbols: readonly InstrumentSymbol[];
};

// The sidebar's way to the account: the nickname once signed in, otherwise the login screen.
function AccountLink({ path }: { path: string }) {
  const { auth } = useAuth();
  if (auth.status === 'signedIn') {
    return (
      <a
        href="#/settings"
        aria-current={
          path === '/settings' ? 'page' : path === '/settings/account' ? 'location' : undefined
        }
      >
        {auth.user.nickname} 님
      </a>
    );
  }
  if (auth.status === 'signedOut') {
    return (
      <a href="#/login" aria-current={path === '/login' ? 'page' : undefined}>
        로그인
      </a>
    );
  }
  return null;
}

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
        <nav className="account" aria-label="계정">
          <AccountLink path={path} />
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
