import { useEffect, useRef, useState } from 'react';
import { submitConditions, type ConditionsOutcome } from './conditionsApi';
import type { FieldError } from './conditionsModel';

type Submission = ConditionsOutcome | { status: 'submitting' };
type FormRevision = { key: string; token: symbol; result?: Submission };
type PendingRequest = { token: symbol; controller: AbortController };

// A form can return to the same key while an older request still exists.
export function useConditionSubmission(requestKey: string) {
  const [current, setCurrent] = useState<FormRevision>(() => ({
    key: requestKey,
    token: Symbol(),
  }));
  if (current.key !== requestKey) setCurrent({ key: requestKey, token: Symbol() });
  const { token } = current;

  const pending = useRef<PendingRequest | undefined>(undefined);
  useEffect(
    () => () => {
      const request = pending.current;
      if (request?.token === token) request.controller.abort();
    },
    [token],
  );

  function setResult(result: Submission) {
    setCurrent((previous) => (previous.token === token ? { ...previous, result } : previous));
  }

  async function submit(errors: FieldError[]) {
    const previous = pending.current;
    if (previous?.token === token && !previous.controller.signal.aborted) return;
    previous?.controller.abort();
    if (errors.length) {
      setResult({ status: 'rejected', errors });
      return;
    }

    const controller = new AbortController();
    pending.current = { token, controller };
    setResult({ status: 'submitting' });
    let result: ConditionsOutcome;
    try {
      result = await submitConditions(requestKey, controller.signal);
    } catch {
      result = { status: 'failed' };
    } finally {
      if (pending.current?.controller === controller) pending.current = undefined;
    }
    if (!controller.signal.aborted) setResult(result);
  }

  return { result: current.key === requestKey ? current.result : undefined, submit };
}
