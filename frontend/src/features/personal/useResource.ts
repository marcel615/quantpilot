import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '../auth/index';
import type { Outcome } from './client';

export type Resource<T> =
  | { status: 'loading' }
  | { status: 'ready'; data: T }
  | { status: 'rejected'; message: string }
  | { status: 'failed' };

// Loads one personal-data resource when the screen opens and again on `reload`. A request that finds the sign-in
// ended takes the app to the signed-out state, which the screen's login gate then shows.
export function useResource<T>(load: (signal: AbortSignal) => Promise<Outcome<T>>) {
  const { signedOut } = useAuth();
  const [state, setState] = useState<Resource<T>>({ status: 'loading' });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal)
      .then((outcome) => {
        if (controller.signal.aborted) return;
        if (outcome.status === 'ok') setState({ status: 'ready', data: outcome.data });
        else if (outcome.status === 'signedOut') signedOut();
        else if (outcome.status === 'rejected')
          setState({ status: 'rejected', message: outcome.message });
        else setState({ status: 'failed' });
      })
      .catch(() => {
        if (!controller.signal.aborted) setState({ status: 'failed' });
      });
    return () => controller.abort();
  }, [load, attempt, signedOut]);

  const reload = useCallback(() => {
    setState({ status: 'loading' });
    setAttempt((count) => count + 1);
  }, []);
  return { state, reload };
}
