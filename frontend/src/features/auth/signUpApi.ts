import { readApiError, type FieldError } from '../../shared/apiError';
import { isFiniteNumber, isRecord, isString } from '../../shared/json';

// Every call ends in one of these: the payload, a rejection the user can act on, or an unusable response.
export type ApiOutcome<T> =
  | { status: 'ok'; data: T }
  | { status: 'rejected'; code: string; message: string; errors: FieldError[] }
  | { status: 'failed'; message?: string };

export type CodeIssued = { expiresInSeconds: number; resendAvailableInSeconds: number };
export type CodeConfirmed = { verificationToken: string; expiresInSeconds: number };
export type Registered = { id: string; email: string; nickname: string };

// Error codes the signup form explains to the user; anything else is a general failure.
const ACTIONABLE_CODES = /^(AUTH_|REQUEST_INVALID$|REQUEST_BODY_UNREADABLE$)/;

export async function post<T>(
  path: string,
  body: Record<string, string | boolean>,
  isPayload: (value: unknown) => value is T,
  signal: AbortSignal,
  headers: Record<string, string> = {},
): Promise<ApiOutcome<T>> {
  const response = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(body),
    signal,
  });
  if (response.ok) {
    const payload: unknown = await response.json().catch(() => undefined);
    return isPayload(payload) ? { status: 'ok', data: payload } : { status: 'failed' };
  }
  const error = await readApiError(response);
  if (error && ACTIONABLE_CODES.test(error.code)) {
    return { status: 'rejected', code: error.code, message: error.message, errors: error.errors };
  }
  return { status: 'failed', message: error?.message };
}

function isCodeIssued(value: unknown): value is CodeIssued {
  return (
    isRecord(value) &&
    isFiniteNumber(value.expiresInSeconds) &&
    isFiniteNumber(value.resendAvailableInSeconds)
  );
}

function isCodeConfirmed(value: unknown): value is CodeConfirmed {
  return (
    isRecord(value) && isString(value.verificationToken) && isFiniteNumber(value.expiresInSeconds)
  );
}

function isRegistered(value: unknown): value is Registered {
  return isRecord(value) && isString(value.id) && isString(value.email) && isString(value.nickname);
}

export function requestVerificationCode(email: string, signal: AbortSignal) {
  return post('/api/auth/signup/verification-codes', { email }, isCodeIssued, signal);
}

export function confirmVerificationCode(email: string, code: string, signal: AbortSignal) {
  return post(
    '/api/auth/signup/verification-codes/confirm',
    { email, code },
    isCodeConfirmed,
    signal,
  );
}

export function register(
  body: { email: string; nickname: string; password: string; verificationToken: string },
  signal: AbortSignal,
) {
  return post('/api/auth/signup', body, isRegistered, signal);
}
