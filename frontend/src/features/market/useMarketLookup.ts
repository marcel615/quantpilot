import { useEffect, useState } from 'react';
import { readApiError } from '../../shared/apiError';

type Lookup<T> =
  { status: 'idle' | 'loading' | 'missing' | 'error' } | { status: 'ready'; data: T };

// Only the service's own "unsupported instrument" answer means the symbol is missing;
// any other 404, e.g. from a proxy, is a failure the user can retry.
async function isMissing(response: Response) {
  const error = await readApiError(response);
  return response.status === 404 && error?.code === 'MARKET_INSTRUMENT_NOT_FOUND';
}

async function readData<T>(
  response: Response,
  isData: (value: unknown) => value is T,
): Promise<Lookup<T>> {
  const payload: unknown = await response.json();
  return isData(payload) ? { status: 'ready', data: payload } : { status: 'error' };
}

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
        const lookup: Lookup<T> = result.ok
          ? await readData(result, isData)
          : { status: (await isMissing(result)) ? 'missing' : 'error' };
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
