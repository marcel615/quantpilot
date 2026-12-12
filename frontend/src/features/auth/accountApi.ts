import { csrfHeaders } from '../../shared/csrf';
import { send, sendForNothing } from './apiClient';
import { isCurrentUser } from './sessionApi';

export async function changeNickname(nickname: string, signal: AbortSignal) {
  return send(
    'PATCH',
    '/api/auth/me',
    { nickname },
    isCurrentUser,
    signal,
    await csrfHeaders(signal),
  );
}

export async function changePassword(
  body: { currentPassword: string; newPassword: string },
  signal: AbortSignal,
) {
  return sendForNothing('PUT', '/api/auth/me/password', body, signal, await csrfHeaders(signal));
}

// Deletes the account of the session after the current password is confirmed; every device is signed out.
export async function withdraw(password: string, signal: AbortSignal) {
  return sendForNothing(
    'POST',
    '/api/auth/me/withdrawal',
    { password },
    signal,
    await csrfHeaders(signal),
  );
}
