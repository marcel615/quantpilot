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
