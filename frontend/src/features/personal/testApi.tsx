import { vi } from 'vitest';

export const alice = { id: 'u-1', email: 'alice@example.com', nickname: '앨리스' };

export const apiError = (status: number, code: string, message: string, errors: unknown[] = []) =>
  Response.json({ code, message, errors }, { status });

export type Call = { key: string; body: unknown; headers: Headers };

// Answers fetch by "METHOD /path" like the Spring API would; whatever a test did not route is a server error, and the
// calls made are recorded to check what was sent. The login check answers "signed in" unless a route says otherwise.
export function stubApi(routes: Record<string, (body: unknown, headers: Headers) => Response>) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn((path: string, init?: RequestInit) => {
      const key = `${init?.method ?? 'GET'} ${path}`;
      const body: unknown = init?.body ? JSON.parse(String(init.body)) : undefined;
      const headers = new Headers(init?.headers);
      calls.push({ key, body, headers });
      const route = routes[key] ?? (key === 'GET /api/auth/me' ? () => Response.json(alice) : null);
      return Promise.resolve(route ? route(body, headers) : new Response('', { status: 500 }));
    }),
  );
  return {
    calls,
    sent: (key: string) => calls.filter((call) => call.key === key).map((call) => call.body),
  };
}
