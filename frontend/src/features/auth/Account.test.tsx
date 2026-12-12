import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import Account from './Account';
import { AuthProvider, useAuth } from './AuthContext';

const alice = { id: 'u-1', email: 'alice@example.com', nickname: '앨리스' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

function apiError(status: number, code: string, message: string, errors: unknown[] = []) {
  return Response.json({ code, message, errors }, { status });
}

function callOf(fetchMock: ReturnType<typeof vi.fn>, call: number) {
  const [path, init] = fetchMock.mock.calls[call] as [string, RequestInit];
  return { path, init, body: JSON.parse(String(init.body ?? 'null')) as Record<string, string> };
}

// What the sidebar shows, so a test can see that a change reached the shared login state.
function Sidebar() {
  const { auth } = useAuth();
  return (
    <p>{auth.status === 'signedIn' ? `사이드바: ${auth.user.nickname}` : '사이드바: 비로그인'}</p>
  );
}

function renderAccount() {
  return render(
    <AuthProvider>
      <Sidebar />
      <Account />
    </AuthProvider>,
  );
}

it('shows the profile and changes the nickname for the whole app', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(Response.json({ ...alice, nickname: '새 닉네임' }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  const input = await screen.findByLabelText('닉네임 (2~20자)');
  expect(screen.getByText('alice@example.com')).toBeTruthy();
  await user.clear(input);
  await user.type(input, ' 새 닉네임 ');
  await user.click(screen.getByRole('button', { name: '닉네임 변경' }));

  expect(await screen.findByText('닉네임을 변경했습니다.')).toBeTruthy();
  expect(screen.getByText('사이드바: 새 닉네임')).toBeTruthy();
  const { path, init, body } = callOf(fetchMock, 1);
  expect(path).toBe('/api/auth/me');
  expect(init.method).toBe('PATCH');
  expect(body).toEqual({ nickname: '새 닉네임' });
  expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('token-1');
});

it('explains an invalid nickname before sending and keeps the input', async () => {
  const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(alice));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  const input = await screen.findByLabelText('닉네임 (2~20자)');
  await user.clear(input);
  await user.type(input, 'a');
  await user.click(screen.getByRole('button', { name: '닉네임 변경' }));

  expect(await screen.findByText('닉네임은 앞뒤 공백 없이 2~20자여야 합니다.')).toBeTruthy();
  expect((input as HTMLInputElement).value).toBe('a');
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it('shows the server message under the nickname and keeps the input', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(400, 'REQUEST_INVALID', '요청 값을 확인해 주세요.', [
        { field: 'nickname', message: '서버가 거절한 닉네임입니다.' },
      ]),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  const input = await screen.findByLabelText('닉네임 (2~20자)');
  await user.clear(input);
  await user.type(input, '새닉네임');
  await user.click(screen.getByRole('button', { name: '닉네임 변경' }));

  expect(await screen.findByText('서버가 거절한 닉네임입니다.')).toBeTruthy();
  expect((input as HTMLInputElement).value).toBe('새닉네임');
  expect(screen.getByText('사이드바: 앨리스')).toBeTruthy();
});

it('changes the password and says that other devices were signed out', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호'), 'Passw0rd-secret');
  await user.type(screen.getByLabelText(/^새 비밀번호 \(/), 'N3w-password-ok');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'N3w-password-ok');
  await user.click(screen.getByRole('button', { name: '비밀번호 변경' }));

  expect(await screen.findByText(/다른 기기에서는 로그아웃되었습니다/)).toBeTruthy();
  const { path, init, body } = callOf(fetchMock, 1);
  expect(path).toBe('/api/auth/me/password');
  expect(init.method).toBe('PUT');
  expect(body).toEqual({ currentPassword: 'Passw0rd-secret', newPassword: 'N3w-password-ok' });
  expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('token-1');
  expect((screen.getByLabelText('현재 비밀번호') as HTMLInputElement).value).toBe('');
});

it('checks the new password before sending', async () => {
  const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(alice));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText(/^새 비밀번호 \(/), 'short1');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'other');
  await user.click(screen.getByRole('button', { name: '비밀번호 변경' }));

  expect(await screen.findByText('현재 비밀번호를 입력해 주세요.')).toBeTruthy();
  expect(
    screen.getByText('비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.'),
  ).toBeTruthy();
  expect(screen.getByText('비밀번호가 서로 다릅니다.')).toBeTruthy();
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it('shows a wrong current password under that input and keeps every input', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(400, 'AUTH_CURRENT_PASSWORD_INVALID', '현재 비밀번호가 올바르지 않습니다.'),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호'), 'Wrong-pass1');
  await user.type(screen.getByLabelText(/^새 비밀번호 \(/), 'N3w-password-ok');
  await user.type(screen.getByLabelText('새 비밀번호 확인'), 'N3w-password-ok');
  await user.click(screen.getByRole('button', { name: '비밀번호 변경' }));

  expect(await screen.findByText('현재 비밀번호가 올바르지 않습니다.')).toBeTruthy();
  expect((screen.getByLabelText('현재 비밀번호') as HTMLInputElement).value).toBe('Wrong-pass1');
  expect((screen.getByLabelText(/^새 비밀번호 \(/) as HTMLInputElement).value).toBe(
    'N3w-password-ok',
  );
});

it('falls back to the signed-out view when the session has ended', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.'));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  const input = await screen.findByLabelText('닉네임 (2~20자)');
  await user.clear(input);
  await user.type(input, '새닉네임');
  await user.click(screen.getByRole('button', { name: '닉네임 변경' }));

  expect(await screen.findByText('로그인하면 내 정보를 확인하고 바꿀 수 있습니다.')).toBeTruthy();
  expect(screen.getByText('사이드바: 비로그인')).toBeTruthy();
});

it('asks to sign in when nobody is signed in', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValueOnce(apiError(401, 'AUTH_REQUIRED', '로그인이 필요합니다.')),
  );
  renderAccount();

  expect(await screen.findByText('로그인하면 내 정보를 확인하고 바꿀 수 있습니다.')).toBeTruthy();
  expect(screen.getByRole('link', { name: '로그인' })).toBeTruthy();
});

it('withdraws after the password and the confirmation, then shows the result signed out', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(new Response(null, { status: 204 }));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));

  expect(await screen.findByText(/탈퇴가 완료되었습니다/)).toBeTruthy();
  expect(screen.getByText('사이드바: 비로그인')).toBeTruthy();
  expect(screen.getByRole('link', { name: '이메일로 회원가입' })).toBeTruthy();
  const { path, init, body } = callOf(fetchMock, 1);
  expect(path).toBe('/api/auth/me/withdrawal');
  expect(init.method).toBe('POST');
  expect(body).toEqual({ userId: 'u-1', password: 'Passw0rd-secret' });
  expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('token-1');
});

it('asks for the password and the confirmation before sending a withdrawal', async () => {
  const fetchMock = vi.fn().mockResolvedValueOnce(Response.json(alice));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.click(await screen.findByRole('button', { name: '회원 탈퇴' }));

  expect(await screen.findByText('탈퇴하면 되돌릴 수 없다는 안내를 확인해 주세요.')).toBeTruthy();
  expect(
    (screen.getByLabelText('현재 비밀번호 (본인 확인)') as HTMLInputElement).getAttribute(
      'aria-invalid',
    ),
  ).toBe('true');
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

it('keeps the account screen when the withdrawal password is wrong or limited', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(400, 'AUTH_CURRENT_PASSWORD_INVALID', '현재 비밀번호가 올바르지 않습니다.'),
    )
    .mockResolvedValueOnce(
      apiError(
        429,
        'AUTH_WITHDRAWAL_TOO_MANY_ATTEMPTS',
        '현재 비밀번호를 여러 번 잘못 입력했습니다. 잠시 후(최대 15분) 다시 시도해 주세요.',
      ),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  const input = await screen.findByLabelText('현재 비밀번호 (본인 확인)');
  await user.type(input, 'Wrong-pass1');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));

  expect(await screen.findByText('현재 비밀번호가 올바르지 않습니다.')).toBeTruthy();
  expect((input as HTMLInputElement).value).toBe('Wrong-pass1');
  expect(screen.getByText('사이드바: 앨리스')).toBeTruthy();

  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));
  expect(await screen.findByText(/여러 번 잘못 입력했습니다/)).toBeTruthy();
  expect(screen.getByText('사이드바: 앨리스')).toBeTruthy();
});

it('says to try again when the withdrawal fails on the server', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(500, 'SERVER_INTERNAL_ERROR', '서버에서 요청을 처리하지 못했습니다.'),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));

  expect(await screen.findByText('서버에서 요청을 처리하지 못했습니다.')).toBeTruthy();
  expect(screen.getByText('사이드바: 앨리스')).toBeTruthy();
});

it('clears the forms when the session changes to another user', async () => {
  const bob = { id: 'u-2', email: 'bob@example.com', nickname: '밥' };
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(Response.json(bob));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.type(screen.getByLabelText('현재 비밀번호'), 'Passw0rd-secret');

  // The tab comes back into view after another user signed in elsewhere in the same browser.
  document.dispatchEvent(new Event('visibilitychange'));

  expect(await screen.findByText('사이드바: 밥')).toBeTruthy();
  expect(screen.getByText('bob@example.com')).toBeTruthy();
  expect((screen.getByLabelText('현재 비밀번호 (본인 확인)') as HTMLInputElement).value).toBe('');
  expect(
    (screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }) as HTMLInputElement)
      .checked,
  ).toBe(false);
  expect((screen.getByLabelText('현재 비밀번호') as HTMLInputElement).value).toBe('');
});

it('refuses to withdraw another account than the one on screen and shows the current one', async () => {
  const bob = { id: 'u-2', email: 'bob@example.com', nickname: '밥' };
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(
        409,
        'AUTH_ACCOUNT_MISMATCH',
        '로그인한 계정이 바뀌었습니다. 현재 계정을 다시 확인한 뒤 시도해 주세요.',
      ),
    )
    .mockResolvedValueOnce(Response.json(bob));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));

  expect(await screen.findByText(/로그인한 계정이 바뀌었습니다/)).toBeTruthy();
  expect(await screen.findByText('사이드바: 밥')).toBeTruthy();
  expect(screen.getByText('bob@example.com')).toBeTruthy();
  expect((screen.getByLabelText('현재 비밀번호 (본인 확인)') as HTMLInputElement).value).toBe('');
  expect(callOf(fetchMock, 1).body).toEqual({ userId: 'u-1', password: 'Passw0rd-secret' });
  expect(callOf(fetchMock, 2).path).toBe('/api/auth/me');
});

it('shows the account of a user who signs in after the withdrawal', async () => {
  const bob = { id: 'u-2', email: 'bob@example.com', nickname: '밥' };
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(new Response(null, { status: 204 }))
    .mockResolvedValueOnce(Response.json(bob));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));
  expect(await screen.findByText(/탈퇴가 완료되었습니다/)).toBeTruthy();

  // Bob signs in in another tab, and this tab comes back into view.
  document.dispatchEvent(new Event('visibilitychange'));

  expect(await screen.findByText('bob@example.com')).toBeTruthy();
  expect(screen.queryByText(/탈퇴가 완료되었습니다/)).toBeNull();
});

it('takes the old account away at once after a mismatch, also while the check is slow or fails', async () => {
  const bob = { id: 'u-2', email: 'bob@example.com', nickname: '밥' };
  let answerCheck: (response: Response) => void = () => {};
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(alice))
    .mockResolvedValueOnce(
      apiError(
        409,
        'AUTH_ACCOUNT_MISMATCH',
        '로그인한 계정이 바뀌었습니다. 현재 계정을 다시 확인한 뒤 시도해 주세요.',
      ),
    )
    .mockReturnValueOnce(
      new Promise<Response>((resolve) => {
        answerCheck = resolve;
      }),
    )
    .mockResolvedValueOnce(Response.json(bob));
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  renderAccount();

  await user.type(await screen.findByLabelText('현재 비밀번호 (본인 확인)'), 'Passw0rd-secret');
  await user.click(screen.getByRole('checkbox', { name: /되돌릴 수 없음을 확인했습니다/ }));
  await user.type(screen.getByLabelText('닉네임 (2~20자)'), '변경');
  await user.click(screen.getByRole('button', { name: '회원 탈퇴' }));

  // While the login state is checked again, no form of the old account is on screen.
  expect(await screen.findByText('로그인 상태를 확인하는 중입니다.')).toBeTruthy();
  expect(screen.getByText(/로그인한 계정이 바뀌었습니다/)).toBeTruthy();
  expect(screen.queryByLabelText('현재 비밀번호 (본인 확인)')).toBeNull();
  expect(screen.queryByLabelText('닉네임 (2~20자)')).toBeNull();
  expect(screen.queryByText('alice@example.com')).toBeNull();

  // The check fails: the user can try again, still without the old forms.
  answerCheck(apiError(500, 'SERVER_INTERNAL_ERROR', '서버에서 요청을 처리하지 못했습니다.'));
  expect(await screen.findByText('로그인 상태를 확인하지 못했습니다.')).toBeTruthy();
  expect(screen.getByText(/로그인한 계정이 바뀌었습니다/)).toBeTruthy();
  expect(screen.queryByLabelText('닉네임 (2~20자)')).toBeNull();

  await user.click(screen.getByRole('button', { name: '다시 확인' }));
  expect(await screen.findByText('bob@example.com')).toBeTruthy();
  expect((screen.getByLabelText('현재 비밀번호 (본인 확인)') as HTMLInputElement).value).toBe('');
  expect((screen.getByLabelText('닉네임 (2~20자)') as HTMLInputElement).value).toBe('밥');
});
