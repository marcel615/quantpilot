import { expect, it } from 'vitest';

import {
  normalizeEmail,
  validateCode,
  validateEmail,
  validateNickname,
  validatePassword,
  validatePasswordConfirmation,
} from './signUpModel';

it('accepts a trimmed email and rejects a blank or malformed one', () => {
  expect(normalizeEmail('  User@Example.com ')).toBe('User@Example.com');
  expect(validateEmail(' user@example.com ')).toBeUndefined();
  expect(validateEmail('   ')).toBe('이메일을 입력해 주세요.');
  expect(validateEmail('user@example')).toBe('이메일 형식을 확인해 주세요.');
  expect(validateEmail('a b@example.com')).toBe('이메일 형식을 확인해 주세요.');
  for (const unsafe of ['x<a@b.co>', '<a@b.co>', 'a,b@c.com', 'ü@b.co', 'a@b.co;c@d.co']) {
    expect(validateEmail(unsafe)).toBe('이메일 형식을 확인해 주세요.');
  }
  expect(validateEmail('first.last+tag@sub-domain.example.co.kr')).toBeUndefined();
  expect(validateEmail('a'.repeat(250) + '@x.io')).toBe('이메일 형식을 확인해 주세요.');
});

it('requires a six digit code', () => {
  expect(validateCode('123456')).toBeUndefined();
  expect(validateCode('')).toBe('인증번호를 입력해 주세요.');
  expect(validateCode('12345')).toBe('인증번호는 숫자 6자리입니다.');
  expect(validateCode('12345a')).toBe('인증번호는 숫자 6자리입니다.');
});

it('limits the nickname to 2-20 characters without edge whitespace', () => {
  expect(validateNickname('퀀트')).toBeUndefined();
  expect(validateNickname('a'.repeat(20))).toBeUndefined();
  expect(validateNickname('a'.repeat(21))).toBeDefined();
  expect(validateNickname('a')).toBeDefined();
  expect(validateNickname(' ab')).toBeDefined();
  expect(validateNickname('')).toBe('닉네임을 입력해 주세요.');
});

it('requires a password of 8-64 characters with a letter and a digit', () => {
  expect(validatePassword('abcd1234')).toBeUndefined();
  expect(validatePassword('')).toBe('비밀번호를 입력해 주세요.');
  expect(validatePassword('abcdefgh')).toBeDefined();
  expect(validatePassword('12345678')).toBeDefined();
  expect(validatePassword('abc123')).toBeDefined();
  expect(validatePassword('a1'.repeat(33))).toBeDefined();
  expect(validatePassword('가'.repeat(25) + 'a1')).toBe(
    '비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.',
  );
});

it('compares the confirmation with the password', () => {
  expect(validatePasswordConfirmation('abcd1234', 'abcd1234')).toBeUndefined();
  expect(validatePasswordConfirmation('abcd1234', 'abcd12345')).toBe('비밀번호가 서로 다릅니다.');
});
