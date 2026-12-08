import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import PasswordReset from './PasswordReset';

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const issued = { expiresInSeconds: 300, resendAvailableInSeconds: 60 };
const confirmed = { verificationToken: 'token-value', expiresInSeconds: 600 };

function apiError(status: number, code: string, message: string, errors: unknown[] = []) {
  return Response.json({ code, message, errors }, { status });
}

function requestOf(fetchMock: ReturnType<typeof vi.fn>, call: number) {
  const [path, init] = fetchMock.mock.calls[call] as [string, RequestInit];
  return {
    path,
    method: init.method,
    body: JSON.parse(String(init.body)) as Record<string, string>,
    headers: init.headers as Record<string, string>,
  };
}

it('walks through email verification, code confirmation and the new password', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(Response.json(confirmed))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<PasswordReset />);

  await user.type(screen.getByLabelText('이메일'), ' Alice@Example.com ');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  expect(await screen.findByLabelText('인증번호')).toBeTruthy();
  expect(requestOf(fetchMock, 0)).toMatchObject({
    path: '/api/auth/password-reset/verification-codes',
    method: 'POST',
    body: { email: 'Alice@Example.com' },
  });
  expect(screen.getByText(/가입한 이메일이면/)).toBeTruthy();

  await user.type(screen.getByLabelText('인증번호'), '123456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));
  expect(await screen.findByLabelText(/^새 비밀번호 \(/)).toBeTruthy();
  expect(requestOf(fetchMock, 1)).toMatchObject({
    path: '/api/auth/password-reset/verification-codes/confirm',
    body: { email: 'Alice@Example.com', code: '123456' },
  });

  await user.type(screen.getByLabelText(/^새 비밀번호 \(/), 'N3w-password-ok');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'N3w-password-ok');
  await user.click(screen.getByRole('button', { name: '비밀번호 재설정' }));

  expect(await screen.findByText('비밀번호를 재설정했습니다')).toBeTruthy();
  const reset = requestOf(fetchMock, 2);
  expect(reset).toMatchObject({
    path: '/api/auth/password-reset',
    method: 'POST',
    body: {
      email: 'Alice@Example.com',
      verificationToken: 'token-value',
      newPassword: 'N3w-password-ok',
    },
  });
  expect(reset.headers['X-XSRF-TOKEN']).toBeUndefined();
  expect(screen.getByRole('link', { name: '로그인하기' })).toBeTruthy();
});

it('validates the email before sending', async () => {
  const fetchMock = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<PasswordReset />);

  await user.type(screen.getByLabelText('이메일'), 'not-an-email');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));

  expect(await screen.findByText('이메일 형식을 확인해 주세요.')).toBeTruthy();
  expect(fetchMock).not.toHaveBeenCalled();
});

it('shows a wrong code under the code input and keeps it', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(apiError(400, 'AUTH_CODE_INVALID', '인증번호가 일치하지 않습니다.'));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<PasswordReset />);

  await user.type(screen.getByLabelText('이메일'), 'alice@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '000000');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));

  expect(await screen.findByText('인증번호가 일치하지 않습니다.')).toBeTruthy();
  expect((screen.getByLabelText('인증번호') as HTMLInputElement).value).toBe('000000');
});

it('returns to the code step when the verification has expired', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(Response.json(confirmed))
    .mockResolvedValueOnce(
      apiError(400, 'AUTH_VERIFICATION_REQUIRED', '이메일 인증이 필요하거나 만료되었습니다.'),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<PasswordReset />);

  await user.type(screen.getByLabelText('이메일'), 'alice@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '123456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));
  await user.type(await screen.findByLabelText(/^새 비밀번호 \(/), 'N3w-password-ok');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'N3w-password-ok');
  await user.click(screen.getByRole('button', { name: '비밀번호 재설정' }));

  expect(await screen.findByText('이메일 인증이 필요하거나 만료되었습니다.')).toBeTruthy();
  expect(screen.getByLabelText('인증번호')).toBeTruthy();
});

it('checks the new password before sending', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(Response.json(confirmed));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<PasswordReset />);

  await user.type(screen.getByLabelText('이메일'), 'alice@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '123456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));
  await user.type(await screen.findByLabelText(/^새 비밀번호 \(/), 'short1');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'different');
  await user.click(screen.getByRole('button', { name: '비밀번호 재설정' }));

  expect(
    await screen.findByText('비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.'),
  ).toBeTruthy();
  expect(screen.getByText('비밀번호가 서로 다릅니다.')).toBeTruthy();
  expect(fetchMock).toHaveBeenCalledTimes(2);
});
