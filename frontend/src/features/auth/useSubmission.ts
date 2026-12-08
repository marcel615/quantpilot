import { useCallback, useEffect, useRef, useState } from 'react';
import type { ApiOutcome } from './apiClient';

// Runs one request at a time for a form: a newer request cancels the older one, a thrown error becomes a failure and
// leaving the screen cancels whatever is still running. `undefined` means the request was cancelled.
export function useSubmission() {
  const pending = useRef<AbortController | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => () => pending.current?.abort(), []);

  const run = useCallback(
    async <T>(
      request: (signal: AbortSignal) => Promise<ApiOutcome<T>>,
    ): Promise<ApiOutcome<T> | undefined> => {
      pending.current?.abort();
      const controller = new AbortController();
      pending.current = controller;
      setSubmitting(true);
      try {
        return await request(controller.signal);
      } catch {
        return controller.signal.aborted ? undefined : { status: 'failed' };
      } finally {
        if (pending.current === controller) {
          pending.current = null;
          setSubmitting(false);
        }
      }
    },
    [],
  );

  const cancel = useCallback(() => {
    pending.current?.abort();
    pending.current = null;
    setSubmitting(false);
  }, []);

  return { submitting, run, cancel };
}
