import { cleanup, render, screen } from '@testing-library/react';
import { useState } from 'react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from './AuthContext';
import { AccountPanel } from './AccountPanel';
import Login from './Login';

const alice = { id: 'u-1', email: 'alice@example.com', nickname: '앨리스' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  window.location.hash = '#/login';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

function apiError(status: number, code: string, message: string, errors: unknown[] = []) {
  return Response.json({ code, message, errors }, { status });
}

function signedOut() {
  return apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.');
}

function callOf(fetchMock: ReturnType<typeof vi.fn>, call: number) {
  const [path, init] = fetchMock.mock.calls[call] as [string, RequestInit | undefined];
  return { path, init };
}

function renderWithAuth(ui: React.ReactNode) {
  return render(<AuthProvider>{ui}</AuthProvider>);
}

it('signs in with the CSRF header and the stay-signed-in choice, then shares the user', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(signedOut())
    .mockResolvedValueOnce(Response.json(alice));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(
    <>
      <Login />
      <AccountPanel />
    </>,
  );

  await user.type(screen.getByLabelText('이메일'), ' Alice@Example.com ');
  await user.type(screen.getByLabelText('비밀번호'), 'Passw0rd-secret');
  await user.click(screen.getByLabelText(/로그인 유지/));
  await user.click(screen.getByRole('button', { name: '로그인' }));

  expect(await screen.findByText(/앨리스.*계정으로 로그인한 상태입니다/)).toBeTruthy();
  expect(screen.getByText('alice@example.com', { exact: false })).toBeTruthy();
  const { path, init } = callOf(fetchMock, 1);
  expect(path).toBe('/api/auth/login');
  expect(JSON.parse(String(init?.body))).toEqual({
    email: 'Alice@Example.com',
    password: 'Passw0rd-secret',
    rememberMe: true,
  });
  expect((init?.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('token-1');
  expect(window.location.hash).toBe('#/');
});

it('fetches a CSRF token first when the cookie is missing', async () => {
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(signedOut())
    .mockImplementationOnce(() => {
      document.cookie = 'XSRF-TOKEN=fresh; path=/';
      return Promise.resolve(new Response(null, { status: 204 }));
    })
    .mockResolvedValueOnce(Response.json(alice));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<Login />);

  await user.type(screen.getByLabelText('이메일'), 'alice@example.com');
  await user.type(screen.getByLabelText('비밀번호'), 'Passw0rd-secret');
  await user.click(screen.getByRole('button', { name: '로그인' }));

  expect(await screen.findByText('이미 로그인했습니다')).toBeTruthy();
  expect(callOf(fetchMock, 1).path).toBe('/api/auth/csrf');
  const login = callOf(fetchMock, 2);
  expect((login.init?.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('fresh');
});

it('keeps the typed email and password and shows the server message for a failed login', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(signedOut())
      .mockResolvedValueOnce(
        apiError(401, 'AUTH_LOGIN_FAILED', '이메일 또는 비밀번호가 올바르지 않습니다.'),
      ),
  );
  const user = userEvent.setup();
  renderWithAuth(<Login />);

  await user.type(screen.getByLabelText('이메일'), 'alice@example.com');
  await user.type(screen.getByLabelText('비밀번호'), 'wrong-password1');
  await user.click(screen.getByRole('button', { name: '로그인' }));

  expect((await screen.findByRole('alert')).textContent).toBe(
    '이메일 또는 비밀번호가 올바르지 않습니다.',
  );
  expect((screen.getByLabelText('이메일') as HTMLInputElement).value).toBe('alice@example.com');
  expect((screen.getByLabelText('비밀번호') as HTMLInputElement).value).toBe('wrong-password1');
  expect(window.location.hash).toBe('#/login');
});

it('asks for both fields before calling the server', async () => {
  const fetchMock = vi.fn().mockResolvedValueOnce(signedOut());
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<Login />);

  await user.click(screen.getByRole('button', { name: '로그인' }));

  expect(screen.getByText('이메일을 입력해 주세요.')).toBeTruthy();
  expect(screen.getByText('비밀번호를 입력해 주세요.')).toBeTruthy();
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it('signs out of every device from the account panel', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<AccountPanel />);

  await user.click(await screen.findByRole('button', { name: '모든 기기에서 로그아웃' }));

  expect((await screen.findByRole('status')).textContent).toBe('모든 기기에서 로그아웃했습니다.');
  expect(screen.getByRole('link', { name: '로그인' })).toBeTruthy();
  const { path, init } = callOf(fetchMock, 1);
  expect(path).toBe('/api/auth/logout-all');
  expect(init?.method).toBe('POST');
  expect((init?.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('token-1');
});

it('treats an expired session as signed out when logging out', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(signedOut());
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<AccountPanel />);

  await user.click(await screen.findByRole('button', { name: '로그아웃' }));

  expect((await screen.findByRole('status')).textContent).toBe('로그아웃했습니다.');
  expect(callOf(fetchMock, 1).path).toBe('/api/auth/logout');
});

it('reports an unknown login state and checks again on request', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(new Response('bad gateway', { status: 502 }))
    .mockResolvedValueOnce(signedOut());
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<AccountPanel />);

  await user.click(await screen.findByRole('button', { name: '다시 확인' }));

  expect(await screen.findByRole('link', { name: '로그인' })).toBeTruthy();
  expect(fetchMock).toHaveBeenCalledTimes(2);
});

it('checks again when the login screen opens, so a session ended on another device shows the form', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(signedOut());
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  function OpenLater() {
    const [open, setOpen] = useState(false);
    return open ? <Login /> : <button onClick={() => setOpen(true)}>열기</button>;
  }
  renderWithAuth(<OpenLater />);
  await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
  await new Promise((resolve) => setTimeout(resolve, 0));

  await user.click(screen.getByRole('button', { name: '열기' }));

  expect(await screen.findByLabelText('이메일')).toBeTruthy();
  expect(callOf(fetchMock, 1).path).toBe('/api/auth/me');
});

function tabShown() {
  document.dispatchEvent(new Event('visibilitychange'));
}

it('ignores a login check that was already on its way when the user logged out', async () => {
  let answerCheck: (response: Response) => void = () => {};
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockReturnValueOnce(new Promise<Response>((resolve) => (answerCheck = resolve)))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderWithAuth(<AccountPanel />);
  const logoutButton = await screen.findByRole('button', { name: '로그아웃' });

  tabShown();
  await user.click(logoutButton);
  expect((await screen.findByRole('status')).textContent).toBe('로그아웃했습니다.');
  answerCheck(Response.json(alice));
  await new Promise((resolve) => setTimeout(resolve, 0));

  expect(screen.getByRole('link', { name: '로그인' })).toBeTruthy();
  expect(callOf(fetchMock, 1).path).toBe('/api/auth/me');
  expect(callOf(fetchMock, 2).path).toBe('/api/auth/logout');
});

it('keeps the signed-in state when a later check cannot reach the server', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(new Response('bad gateway', { status: 502 }));
  vi.stubGlobal('fetch', fetchMock);
  renderWithAuth(<AccountPanel />);
  await screen.findByRole('button', { name: '로그아웃' });

  tabShown();
  await vi.waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
  await new Promise((resolve) => setTimeout(resolve, 0));

  expect(screen.getByRole('button', { name: '로그아웃' })).toBeTruthy();
  expect(screen.queryByRole('alert')).toBeNull();
});
