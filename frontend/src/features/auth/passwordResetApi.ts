import { post, sendForNothing } from './apiClient';
import { isCodeConfirmed, isCodeIssued } from './signUpApi';

// A reset neither reads nor creates a session, so none of these calls needs the CSRF token.
export function requestResetCode(email: string, signal: AbortSignal) {
  return post('/api/auth/password-reset/verification-codes', { email }, isCodeIssued, signal);
}

export function confirmResetCode(email: string, code: string, signal: AbortSignal) {
  return post(
    '/api/auth/password-reset/verification-codes/confirm',
    { email, code },
    isCodeConfirmed,
    signal,
  );
}

export function resetPassword(
  body: { email: string; verificationToken: string; newPassword: string },
  signal: AbortSignal,
) {
  return sendForNothing('POST', '/api/auth/password-reset', body, signal);
}
