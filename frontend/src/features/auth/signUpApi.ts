import { post } from './apiClient';
import { isFiniteNumber, isRecord, isString } from '../../shared/json';

export type CodeIssued = { expiresInSeconds: number; resendAvailableInSeconds: number };
export type CodeConfirmed = { verificationToken: string; expiresInSeconds: number };
export type Registered = { id: string; email: string; nickname: string };

export function isCodeIssued(value: unknown): value is CodeIssued {
  return (
    isRecord(value) &&
    isFiniteNumber(value.expiresInSeconds) &&
    isFiniteNumber(value.resendAvailableInSeconds)
  );
}

export function isCodeConfirmed(value: unknown): value is CodeConfirmed {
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
