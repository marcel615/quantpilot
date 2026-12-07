import { useEffect, useRef, useState } from 'react';
import { submitConditions, type ConditionsOutcome } from './conditionsApi';
import type { FieldError } from './conditionsModel';

type Submission = ConditionsOutcome | { status: 'submitting' };

// Keep old requests from republishing a result if the form returns to an earlier value.
export function useConditionSubmission(requestKey: string) {
  const [current, setCurrent] = useState<{ key: string; result?: Submission }>({ key: requestKey });
  if (current.key !== requestKey) setCurrent({ key: requestKey });

  const pending = useRef<AbortController | undefined>(undefined);
  useEffect(() => () => pending.current?.abort(), [requestKey]);

  async function submit(errors: FieldError[]) {
    if (pending.current && !pending.current.signal.aborted) return;
    if (errors.length) {
      setCurrent({ key: requestKey, result: { status: 'rejected', errors } });
      return;
    }

    const controller = new AbortController();
    pending.current = controller;
    setCurrent({ key: requestKey, result: { status: 'submitting' } });
    let result: ConditionsOutcome;
    try {
      result = await submitConditions(requestKey, controller.signal);
    } catch {
      result = { status: 'failed' };
    } finally {
      if (pending.current === controller) pending.current = undefined;
    }
    if (!controller.signal.aborted) {
      setCurrent((previous) =>
        previous.key === requestKey ? { key: requestKey, result } : previous,
      );
    }
  }

  return { result: current.key === requestKey ? current.result : undefined, submit };
}
