import { useEffect, useState } from 'react';

type Lookup<T> =
  { status: 'idle' | 'loading' | 'missing' | 'error' } | { status: 'ready'; data: T };

export function useMarketLookup<T>(
  url: string | null,
  isData: (value: unknown) => value is T,
): Lookup<T> & { retry: () => void } {
  const [attempt, setAttempt] = useState(0);
  const [response, setResponse] = useState<{ url: string; attempt: number; lookup: Lookup<T> }>();
  useEffect(() => {
    if (!url) return;
    const request = new AbortController();

    async function load(endpoint: string) {
      try {
        const result = await fetch(endpoint, { signal: request.signal });
        const payload: unknown = result.ok ? await result.json() : null;
        const lookup: Lookup<T> =
          result.ok && isData(payload)
            ? { status: 'ready', data: payload }
            : { status: result.status === 404 ? 'missing' : 'error' };
        if (!request.signal.aborted) setResponse({ url: endpoint, attempt, lookup });
      } catch {
        if (!request.signal.aborted)
          setResponse({ url: endpoint, attempt, lookup: { status: 'error' } });
      }
    }
    void load(url);
    return () => request.abort();
  }, [url, attempt, isData]);

  let lookup: Lookup<T> = { status: 'idle' };
  if (url) {
    lookup =
      response?.url === url && response.attempt === attempt
        ? response.lookup
        : { status: 'loading' };
  }
  return { ...lookup, retry: () => setAttempt((previous) => previous + 1) };
}
