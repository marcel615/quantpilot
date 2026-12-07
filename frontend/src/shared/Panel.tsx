import type { ReactNode } from 'react';
import type { RouteDestination } from './navigation';

export function Card({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="panel">
      <h2>{title}</h2>
      {children}
    </section>
  );
}

export function Action({ to, children }: { to: RouteDestination; children: ReactNode }) {
  return (
    <a className="action" href={'#' + to}>
      {children}
    </a>
  );
}
