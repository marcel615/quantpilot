import { csrfHeaders } from '../../shared/csrf';
import { isRecord, isString } from '../../shared/json';
import { post, type ApiOutcome } from './apiClient';

export type CurrentUser = { id: string; email: string; nickname: string };

// The login state as the server sees it; `failed` means it could not be checked.
export type SessionCheck =
  { status: 'signedIn'; user: CurrentUser } | { status: 'signedOut' } | { status: 'failed' };

export type LogoutResult = 'ok' | 'failed';

export function isCurrentUser(value: unknown): value is CurrentUser {
  return isRecord(value) && isString(value.id) && isString(value.email) && isString(value.nickname);
}

export async function fetchCurrentUser(signal: AbortSignal): Promise<SessionCheck> {
  const response = await fetch('/api/auth/me', { signal, headers: { Accept: 'application/json' } });
  if (response.status === 401) return { status: 'signedOut' };
  if (!response.ok) return { status: 'failed' };
  const payload: unknown = await response.json().catch(() => undefined);
  return isCurrentUser(payload) ? { status: 'signedIn', user: payload } : { status: 'failed' };
}

export async function login(
  body: { email: string; password: string; rememberMe: boolean },
  signal: AbortSignal,
): Promise<ApiOutcome<CurrentUser>> {
  return post('/api/auth/login', body, isCurrentUser, signal, await csrfHeaders(signal));
}

// Ends this device's session, or every session of the user. An expired session (401) is already signed out.
export async function logout(everywhere: boolean, signal: AbortSignal): Promise<LogoutResult> {
  const response = await fetch(everywhere ? '/api/auth/logout-all' : '/api/auth/logout', {
    method: 'POST',
    headers: await csrfHeaders(signal),
    signal,
  });
  return response.ok || response.status === 401 ? 'ok' : 'failed';
}
