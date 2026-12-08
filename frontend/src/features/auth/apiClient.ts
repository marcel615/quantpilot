import { readApiError, type FieldError } from '../../shared/apiError';

// Every call ends in one of these: the payload, a rejection the user can act on, or an unusable response.
export type ApiOutcome<T> =
  | { status: 'ok'; data: T }
  | { status: 'rejected'; code: string; message: string; errors: FieldError[] }
  | { status: 'failed'; message?: string };

// Error codes the account forms explain to the user; anything else is a general failure.
const ACTIONABLE_CODES = /^(AUTH_|REQUEST_INVALID$|REQUEST_BODY_UNREADABLE$)/;

type Method = 'POST' | 'PATCH' | 'PUT';
type Body = Record<string, string | boolean>;

async function rejection(response: Response): Promise<ApiOutcome<never>> {
  const error = await readApiError(response);
  if (error && ACTIONABLE_CODES.test(error.code)) {
    return { status: 'rejected', code: error.code, message: error.message, errors: error.errors };
  }
  return { status: 'failed', message: error?.message };
}

export async function send<T>(
  method: Method,
  path: string,
  body: Body,
  isPayload: (value: unknown) => value is T,
  signal: AbortSignal,
  headers: Record<string, string> = {},
): Promise<ApiOutcome<T>> {
  const response = await fetch(path, {
    method,
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(body),
    signal,
  });
  if (!response.ok) return rejection(response);
  const payload: unknown = await response.json().catch(() => undefined);
  return isPayload(payload) ? { status: 'ok', data: payload } : { status: 'failed' };
}

// For a call whose success is an empty 204 response.
export async function sendForNothing(
  method: Method,
  path: string,
  body: Body,
  signal: AbortSignal,
  headers: Record<string, string> = {},
): Promise<ApiOutcome<null>> {
  const response = await fetch(path, {
    method,
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(body),
    signal,
  });
  return response.ok ? { status: 'ok', data: null } : rejection(response);
}

export function post<T>(
  path: string,
  body: Body,
  isPayload: (value: unknown) => value is T,
  signal: AbortSignal,
  headers: Record<string, string> = {},
): Promise<ApiOutcome<T>> {
  return send('POST', path, body, isPayload, signal, headers);
}
