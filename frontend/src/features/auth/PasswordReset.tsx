import { useEffect, useState, type FormEvent } from 'react';
import { Action } from '../../shared/Panel';
import type { ApiOutcome } from './apiClient';
import { Field } from './Field';
import { splitFieldErrors } from './fieldErrors';
import { confirmResetCode, requestResetCode, resetPassword } from './passwordResetApi';
import {
  CODE_LENGTH,
  normalizeEmail,
  validateCode,
  validateEmail,
  validatePassword,
  validatePasswordConfirmation,
} from './signUpModel';
import { useSubmission } from './useSubmission';

type Step = 'email' | 'code' | 'password' | 'done';
type FieldMessages = Partial<Record<'email' | 'code' | 'newPassword' | 'confirmation', string>>;

const GENERAL_FAILURE = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
const FIELDS = ['email', 'code', 'newPassword'] as const;

// Sets a new password for someone who cannot sign in, after the email proves to be theirs.
export default function PasswordReset() {
  const { submitting, run, cancel } = useSubmission();
  const [step, setStep] = useState<Step>('email');
  const [email, setEmail] = useState('');
  const [code, setCode] = useState('');
  const [token, setToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldMessages>({});
  const [notice, setNotice] = useState('');
  const [info, setInfo] = useState('');
  const [resendAt, setResendAt] = useState(0);
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    if (step !== 'code') return undefined;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [step]);

  const secondsToResend = Math.max(0, Math.ceil((resendAt - now) / 1000));
  const verifiedEmail = normalizeEmail(email);

  async function call<T>(request: (signal: AbortSignal) => Promise<ApiOutcome<T>>) {
    setFieldErrors({});
    setNotice('');
    setInfo('');
    return run(request);
  }

  function showRejection(outcome: Exclude<ApiOutcome<unknown>, { status: 'ok' }>) {
    if (outcome.status === 'failed') {
      setNotice(outcome.message ?? GENERAL_FAILURE);
      return;
    }
    const { fields, rest } = splitFieldErrors(outcome.errors, FIELDS);
    setFieldErrors(fields);
    setNotice(
      Object.keys(fields).length > 0 && rest.length === 0 ? '' : (rest[0] ?? outcome.message),
    );
  }

  async function sendCode(event?: FormEvent) {
    event?.preventDefault();
    const problem = validateEmail(email);
    if (problem) {
      setFieldErrors({ email: problem });
      return;
    }
    const outcome = await call((signal) => requestResetCode(verifiedEmail, signal));
    if (!outcome) return;
    if (outcome.status !== 'ok') {
      showRejection(outcome);
      return;
    }
    setStep('code');
    setCode('');
    setNow(Date.now());
    setResendAt(Date.now() + outcome.data.resendAvailableInSeconds * 1000);
    setInfo(
      `가입한 이메일이면 ${verifiedEmail}로 인증번호를 보냈습니다. ${Math.round(outcome.data.expiresInSeconds / 60)}분 안에 입력해 주세요.`,
    );
  }

  async function confirmCode(event: FormEvent) {
    event.preventDefault();
    const problem = validateCode(code);
    if (problem) {
      setFieldErrors({ code: problem });
      return;
    }
    const outcome = await call((signal) => confirmResetCode(verifiedEmail, code, signal));
    if (!outcome) return;
    if (outcome.status !== 'ok') {
      if (outcome.status === 'rejected' && outcome.code === 'AUTH_CODE_INVALID') {
        setFieldErrors({ code: outcome.message });
      } else {
        showRejection(outcome);
      }
      return;
    }
    setToken(outcome.data.verificationToken);
    setStep('password');
  }

  async function submitPassword(event: FormEvent) {
    event.preventDefault();
    const problems: FieldMessages = {
      newPassword: validatePassword(newPassword),
      confirmation: validatePasswordConfirmation(newPassword, confirmation),
    };
    if (problems.newPassword || problems.confirmation) {
      setFieldErrors(problems);
      return;
    }
    const outcome = await call((signal) =>
      resetPassword({ email: verifiedEmail, verificationToken: token, newPassword }, signal),
    );
    if (!outcome) return;
    if (outcome.status === 'ok') {
      setToken('');
      setNewPassword('');
      setConfirmation('');
      setStep('done');
      return;
    }
    if (outcome.status === 'rejected' && outcome.code === 'AUTH_VERIFICATION_REQUIRED') {
      // The proof expired or was never valid: the email has to be verified again.
      setToken('');
      setStep('code');
      setCode('');
      setNotice(outcome.message);
      return;
    }
    showRejection(outcome);
  }

  function changeEmail() {
    cancel();
    setStep('email');
    setCode('');
    setFieldErrors({});
    setNotice('');
    setInfo('');
  }

  const notices = (
    <>
      {info && <p role="status">{info}</p>}
      {notice && (
        <p role="alert" className="field-error">
          {notice}
        </p>
      )}
    </>
  );

  if (step === 'done') {
    return (
      <section className="panel auth-form">
        <h2>비밀번호를 재설정했습니다</h2>
        <p role="status">모든 기기에서 로그아웃되었습니다. 새 비밀번호로 다시 로그인해 주세요.</p>
        <Action to="/login">로그인하기</Action>
      </section>
    );
  }

  if (step === 'password') {
    return (
      <section className="panel auth-form">
        <h2>새 비밀번호 입력</h2>
        <p>{verifiedEmail} 인증을 마쳤습니다. 새 비밀번호를 입력하세요.</p>
        <form noValidate onSubmit={(event) => void submitPassword(event)}>
          <Field
            id="reset-password"
            label="새 비밀번호 (8~64자, 영문자와 숫자 포함)"
            error={fieldErrors.newPassword}
          >
            <input
              id="reset-password"
              type="password"
              autoComplete="new-password"
              autoFocus
              value={newPassword}
              disabled={submitting}
              aria-invalid={fieldErrors.newPassword ? true : undefined}
              aria-describedby={fieldErrors.newPassword ? 'reset-password-error' : undefined}
              onChange={(event) => setNewPassword(event.target.value)}
            />
          </Field>
          <Field id="reset-confirmation" label="새 비밀번호 확인" error={fieldErrors.confirmation}>
            <input
              id="reset-confirmation"
              type="password"
              autoComplete="new-password"
              value={confirmation}
              disabled={submitting}
              aria-invalid={fieldErrors.confirmation ? true : undefined}
              aria-describedby={fieldErrors.confirmation ? 'reset-confirmation-error' : undefined}
              onChange={(event) => setConfirmation(event.target.value)}
            />
          </Field>
          {notices}
          <button type="submit" disabled={submitting}>
            {submitting ? '변경 중…' : '비밀번호 재설정'}
          </button>
        </form>
      </section>
    );
  }

  if (step === 'code') {
    return (
      <section className="panel auth-form">
        <h2>이메일 인증</h2>
        <p>
          <strong>{verifiedEmail}</strong>로 받은 {CODE_LENGTH}자리 인증번호를 입력하세요.
        </p>
        <form noValidate onSubmit={(event) => void confirmCode(event)}>
          <Field id="reset-code" label="인증번호" error={fieldErrors.code}>
            <input
              id="reset-code"
              type="text"
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={CODE_LENGTH}
              autoFocus
              value={code}
              disabled={submitting}
              aria-invalid={fieldErrors.code ? true : undefined}
              aria-describedby={fieldErrors.code ? 'reset-code-error' : undefined}
              onChange={(event) => setCode(event.target.value.replace(/\D/g, ''))}
            />
          </Field>
          {notices}
          <div className="actions">
            <button type="submit" disabled={submitting}>
              {submitting ? '확인 중…' : '인증 확인'}
            </button>
            <button
              type="button"
              className="secondary-button"
              disabled={submitting || secondsToResend > 0}
              onClick={() => void sendCode()}
            >
              {secondsToResend > 0
                ? `인증번호 다시 받기 (${secondsToResend}초)`
                : '인증번호 다시 받기'}
            </button>
            <button
              type="button"
              className="secondary-button"
              disabled={submitting}
              onClick={changeEmail}
            >
              이메일 변경
            </button>
          </div>
        </form>
      </section>
    );
  }

  return (
    <section className="panel auth-form">
      <h2>비밀번호 재설정</h2>
      <p>가입한 이메일로 6자리 인증번호를 보내 드립니다. 인증 후 새 비밀번호를 설정합니다.</p>
      <form noValidate onSubmit={(event) => void sendCode(event)}>
        <Field id="reset-email" label="이메일" error={fieldErrors.email}>
          <input
            id="reset-email"
            type="text"
            inputMode="email"
            autoComplete="email"
            autoFocus
            value={email}
            disabled={submitting}
            aria-invalid={fieldErrors.email ? true : undefined}
            aria-describedby={fieldErrors.email ? 'reset-email-error' : undefined}
            onChange={(event) => setEmail(event.target.value)}
          />
        </Field>
        {notices}
        <button type="submit" disabled={submitting}>
          {submitting ? '보내는 중…' : '인증번호 받기'}
        </button>
      </form>
      <p>
        <a href="#/login">로그인으로 돌아가기</a>
      </p>
    </section>
  );
}
