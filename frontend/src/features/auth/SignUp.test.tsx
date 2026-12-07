import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';

import SignUp from './SignUp';

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});

const issued = { expiresInSeconds: 600, resendAvailableInSeconds: 60 };
const confirmed = { verificationToken: 'token-value', expiresInSeconds: 1800 };

function apiError(status: number, code: string, message: string, errors: unknown[] = []) {
  return Response.json({ code, message, errors }, { status });
}

function requestOf(fetchMock: ReturnType<typeof vi.fn>, call: number) {
  const [path, init] = fetchMock.mock.calls[call] as [string, RequestInit];
  return { path, body: JSON.parse(String(init.body)) as Record<string, string> };
}

it('walks through email verification, code confirmation and registration', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(Response.json(confirmed))
    .mockResolvedValueOnce(
      Response.json({ id: 'u-1', email: 'user@example.com', nickname: '퀀트' }, { status: 201 }),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), ' User@Example.com ');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  expect(await screen.findByLabelText('인증번호')).toBeTruthy();
  expect(requestOf(fetchMock, 0)).toEqual({
    path: '/api/auth/signup/verification-codes',
    body: { email: 'User@Example.com' },
  });
  expect(
    (screen.getByRole('button', { name: /인증번호 다시 받기/ }) as HTMLButtonElement).disabled,
  ).toBe(true);

  await user.type(screen.getByLabelText('인증번호'), '12a3456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));
  expect(requestOf(fetchMock, 1)).toEqual({
    path: '/api/auth/signup/verification-codes/confirm',
    body: { email: 'User@Example.com', code: '123456' },
  });

  await user.type(await screen.findByLabelText('닉네임 (2~20자)'), ' 퀀트 ');
  await user.type(screen.getByLabelText(/^비밀번호 \(/), 'abcd1234');
  await user.type(screen.getByLabelText('비밀번호 확인'), 'abcd1234');
  await user.click(screen.getByRole('button', { name: '가입하기' }));

  expect(await screen.findByText('가입이 완료되었습니다')).toBeTruthy();
  expect(screen.getByRole('status').textContent).toContain('user@example.com 계정');
  expect(requestOf(fetchMock, 2)).toEqual({
    path: '/api/auth/signup',
    body: {
      email: 'User@Example.com',
      nickname: '퀀트',
      password: 'abcd1234',
      verificationToken: 'token-value',
    },
  });
});

it('does not call the server for an invalid email', async () => {
  const fetchMock = vi.fn();
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'not-an-email');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));

  const message = await screen.findByRole('alert');
  expect(message.textContent).toBe('이메일 형식을 확인해 주세요.');
  expect(screen.getByLabelText('이메일').getAttribute('aria-describedby')).toBe(message.id);
  expect(fetchMock).not.toHaveBeenCalled();
});

it('keeps the code form and shows the server message for a wrong code', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(Response.json(issued))
      .mockResolvedValueOnce(
        apiError(400, 'AUTH_CODE_INVALID', '인증번호가 올바르지 않습니다. 남은 시도 4회'),
      ),
  );
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'user@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '000000');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));

  expect((await screen.findByRole('alert')).textContent).toBe(
    '인증번호가 올바르지 않습니다. 남은 시도 4회',
  );
  expect((screen.getByLabelText('인증번호') as HTMLInputElement).value).toBe('000000');
});

it('sends the user back to the email step when the address is already registered', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(Response.json(issued))
      .mockResolvedValueOnce(Response.json(confirmed))
      .mockResolvedValueOnce(
        apiError(409, 'AUTH_EMAIL_ALREADY_REGISTERED', '이미 가입된 이메일입니다.'),
      ),
  );
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'user@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '123456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));
  await user.type(await screen.findByLabelText('닉네임 (2~20자)'), '퀀트');
  await user.type(screen.getByLabelText(/^비밀번호 \(/), 'abcd1234');
  await user.type(screen.getByLabelText('비밀번호 확인'), 'abcd1234');
  await user.click(screen.getByRole('button', { name: '가입하기' }));

  expect((await screen.findByRole('alert')).textContent).toBe('이미 가입된 이메일입니다.');
  expect(screen.getByLabelText('이메일')).toBeTruthy();
});

it('asks for a new verification when the proof is rejected and keeps the typed profile out of the request until valid', async () => {
  const fetchMock = vi
    .fn()
    .mockResolvedValueOnce(Response.json(issued))
    .mockResolvedValueOnce(Response.json(confirmed))
    .mockResolvedValueOnce(
      apiError(
        400,
        'AUTH_VERIFICATION_REQUIRED',
        '이메일 인증이 만료되었습니다. 다시 인증해 주세요.',
      ),
    );
  vi.stubGlobal('fetch', fetchMock);
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'user@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.type(await screen.findByLabelText('인증번호'), '123456');
  await user.click(screen.getByRole('button', { name: '인증 확인' }));

  await user.type(await screen.findByLabelText('닉네임 (2~20자)'), '퀀트');
  await user.type(screen.getByLabelText(/^비밀번호 \(/), 'short');
  await user.type(screen.getByLabelText('비밀번호 확인'), 'different');
  await user.click(screen.getByRole('button', { name: '가입하기' }));
  expect(fetchMock).toHaveBeenCalledTimes(2);
  expect((await screen.findAllByRole('alert')).length).toBe(2);

  await user.clear(screen.getByLabelText(/^비밀번호 \(/));
  await user.type(screen.getByLabelText(/^비밀번호 \(/), 'abcd1234');
  await user.clear(screen.getByLabelText('비밀번호 확인'));
  await user.type(screen.getByLabelText('비밀번호 확인'), 'abcd1234');
  await user.click(screen.getByRole('button', { name: '가입하기' }));

  expect((await screen.findByRole('alert')).textContent).toBe(
    '이메일 인증이 만료되었습니다. 다시 인증해 주세요.',
  );
  expect(screen.getByLabelText('인증번호')).toBeTruthy();
});

it('returns to the email step when a resend finds the address already registered', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce(Response.json({ ...issued, resendAvailableInSeconds: 0 }))
      .mockResolvedValueOnce(
        apiError(409, 'AUTH_EMAIL_ALREADY_REGISTERED', '이미 가입한 이메일입니다.'),
      ),
  );
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'user@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));
  await user.click(await screen.findByRole('button', { name: '인증번호 다시 받기' }));

  expect((await screen.findByRole('alert')).textContent).toBe('이미 가입한 이메일입니다.');
  expect(screen.getByLabelText('이메일')).toBeTruthy();
});

it('shows a general message when the server is unreachable', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValueOnce(new TypeError('Failed to fetch')));
  const user = userEvent.setup();
  render(<SignUp />);

  await user.type(screen.getByLabelText('이메일'), 'user@example.com');
  await user.click(screen.getByRole('button', { name: '인증번호 받기' }));

  expect((await screen.findByRole('alert')).textContent).toBe(
    '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.',
  );
  expect((screen.getByLabelText('이메일') as HTMLInputElement).value).toBe('user@example.com');
});
