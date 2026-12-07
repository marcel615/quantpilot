// Client-side input rules of the signup form. The server applies the same rules again and stays authoritative.

// ASCII only and without mail address syntax (<>,;:"()[]\), the same rule as the server.
const EMAIL_PATTERN = /^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+$/;
const NICKNAME_PATTERN = /^\S.{0,18}\S$/u;
const PASSWORD_LETTER = /[A-Za-z]/;
const PASSWORD_DIGIT = /[0-9]/;
const MAX_PASSWORD_BYTES = 72;

export const CODE_LENGTH = 6;

export function normalizeEmail(value: string): string {
  return value.trim();
}

export function validateEmail(value: string): string | undefined {
  const email = normalizeEmail(value);
  if (email === '') return '이메일을 입력해 주세요.';
  if (email.length > 254 || !EMAIL_PATTERN.test(email)) return '이메일 형식을 확인해 주세요.';
  return undefined;
}

export function validateCode(value: string): string | undefined {
  if (value === '') return '인증번호를 입력해 주세요.';
  if (!/^\d{6}$/.test(value)) return '인증번호는 숫자 6자리입니다.';
  return undefined;
}

export function validateNickname(value: string): string | undefined {
  if (value === '') return '닉네임을 입력해 주세요.';
  if (!NICKNAME_PATTERN.test(value) || /\p{Cc}/u.test(value))
    return '닉네임은 앞뒤 공백 없이 2~20자여야 합니다.';
  return undefined;
}

export function validatePassword(value: string): string | undefined {
  if (value === '') return '비밀번호를 입력해 주세요.';
  if (
    value.length < 8 ||
    value.length > 64 ||
    !PASSWORD_LETTER.test(value) ||
    !PASSWORD_DIGIT.test(value) ||
    /\p{Cc}/u.test(value)
  ) {
    return '비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.';
  }
  if (new TextEncoder().encode(value).length > MAX_PASSWORD_BYTES)
    return '비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.';
  return undefined;
}

export function validatePasswordConfirmation(password: string, confirmation: string) {
  return password === confirmation ? undefined : '비밀번호가 서로 다릅니다.';
}
