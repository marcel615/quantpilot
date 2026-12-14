import { readApiError, type FieldError } from '../../shared/apiError';
import { accountHeaders, reportAccountChanged } from '../../shared/account';
import { csrfHeaders } from '../../shared/csrf';

// What a personal-data call comes to: the payload, a sign-in that is missing or ended, a refusal the user can act on
// (the server's message is user-safe), or an unusable response.
export type Outcome<T> =
  | { status: 'ok'; data: T }
  | { status: 'signedOut' }
  | { status: 'rejected'; code: string; message: string; errors: FieldError[] }
  | { status: 'failed' };

const ACCOUNT_CHANGED = 'AUTH_ACCOUNT_CHANGED';

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE';

async function refusal(response: Response): Promise<Outcome<never>> {
  if (response.status === 401) return { status: 'signedOut' };
  const error = await readApiError(response);
  // The service words every failure it knows (also an unavailable analysis) in a message that is safe to show.
  if (error) {
    if (error.code === ACCOUNT_CHANGED) reportAccountChanged();
    return { status: 'rejected', code: error.code, message: error.message, errors: error.errors };
  }
  return { status: 'failed' };
}

async function exchange(
  method: Method,
  path: string,
  body: unknown,
  signal: AbortSignal,
): Promise<Response> {
  const headers: Record<string, string> = {
    ...(method === 'GET' ? {} : await csrfHeaders(signal)),
    ...accountHeaders(),
  };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  return fetch(path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
  });
}

export async function call<T>(
  method: Method,
  path: string,
  body: unknown,
  isPayload: (value: unknown) => value is T,
  signal: AbortSignal,
): Promise<Outcome<T>> {
  const response = await exchange(method, path, body, signal);
  if (!response.ok) return refusal(response);
  const payload: unknown = await response.json().catch(() => undefined);
  return isPayload(payload) ? { status: 'ok', data: payload } : { status: 'failed' };
}

// For a call whose success is an empty 204 response.
export async function callForNothing(
  method: Method,
  path: string,
  signal: AbortSignal,
): Promise<Outcome<null>> {
  const response = await exchange(method, path, undefined, signal);
  return response.ok ? { status: 'ok', data: null } : refusal(response);
}
