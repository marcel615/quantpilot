import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react';
import { Action } from '../../shared/Panel';
import type { FieldError } from '../../shared/apiError';
import {
  confirmVerificationCode,
  register,
  requestVerificationCode,
  type ApiOutcome,
} from './signUpApi';
import {
  CODE_LENGTH,
  normalizeEmail,
  validateCode,
  validateEmail,
  validateNickname,
  validatePassword,
  validatePasswordConfirmation,
} from './signUpModel';

type Step = 'email' | 'code' | 'profile' | 'done';
type FieldMessages = Partial<
  Record<'email' | 'code' | 'nickname' | 'password' | 'confirmation', string>
>;

const GENERAL_FAILURE = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
const FIELDS = ['email', 'code', 'nickname', 'password'] as const;

function toFieldMessages(errors: FieldError[]): { fields: FieldMessages; rest: string[] } {
  const fields: FieldMessages = {};
  const rest: string[] = [];
  for (const { field, message } of errors) {
    const known = FIELDS.find((name) => name === field);
    if (known && fields[known] === undefined) fields[known] = message;
    else rest.push(message);
  }
  return { fields, rest };
}

function Field({
  id,
  label,
  error,
  children,
}: {
  id: string;
  label: string;
  error?: string;
  children: ReactNode;
}) {
  return (
    <div className="auth-field">
      <label htmlFor={id}>{label}</label>
      {children}
      {error && (
        <p id={id + '-error'} role="alert" className="field-error">
          {error}
        </p>
      )}
    </div>
  );
}

export default function SignUp() {
  const [step, setStep] = useState<Step>('email');
  const [email, setEmail] = useState('');
  const [code, setCode] = useState('');
  const [token, setToken] = useState('');
  const [nickname, setNickname] = useState('');
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldMessages>({});
  const [notice, setNotice] = useState('');
  const [info, setInfo] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [resendAt, setResendAt] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const pending = useRef<AbortController | null>(null);

  useEffect(() => () => pending.current?.abort(), []);

  useEffect(() => {
    if (step !== 'code') return undefined;
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [step]);

  const secondsToResend = Math.max(0, Math.ceil((resendAt - now) / 1000));
  const verifiedEmail = normalizeEmail(email);

  // Runs one request: clears the previous messages, blocks a second submit and turns a thrown error into a failure.
  async function call<T>(
    request: (signal: AbortSignal) => Promise<ApiOutcome<T>>,
  ): Promise<ApiOutcome<T> | undefined> {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setSubmitting(true);
    setFieldErrors({});
    setNotice('');
    setInfo('');
    try {
      return await request(controller.signal);
    } catch {
      return controller.signal.aborted ? undefined : { status: 'failed' };
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setSubmitting(false);
      }
    }
  }

  function showRejection(outcome: Exclude<ApiOutcome<unknown>, { status: 'ok' }>) {
    if (outcome.status === 'failed') {
      setNotice(outcome.message ?? GENERAL_FAILURE);
      return;
    }
    const { fields, rest } = toFieldMessages(outcome.errors);
    setFieldErrors(fields);
    const hasFieldMessage = Object.keys(fields).length > 0;
    setNotice(hasFieldMessage && rest.length === 0 ? '' : (rest[0] ?? outcome.message));
  }

  async function sendCode(event?: FormEvent) {
    event?.preventDefault();
    const problem = validateEmail(email);
    if (problem) {
      setFieldErrors({ email: problem });
      return;
    }
    const outcome = await call((signal) => requestVerificationCode(verifiedEmail, signal));
    if (!outcome) return;
    if (outcome.status !== 'ok') {
      // A resend can find that the address has been registered meanwhile.
      if (outcome.status === 'rejected' && outcome.code === 'AUTH_EMAIL_ALREADY_REGISTERED') {
        setStep('email');
      }
      showRejection(outcome);
      return;
    }
    setStep('code');
    setCode('');
    setNow(Date.now());
    setResendAt(Date.now() + outcome.data.resendAvailableInSeconds * 1000);
    setInfo(
      `${verifiedEmail}로 인증번호를 보냈습니다. ${Math.round(outcome.data.expiresInSeconds / 60)}분 안에 입력해 주세요.`,
    );
  }

  async function confirmCode(event: FormEvent) {
    event.preventDefault();
    const problem = validateCode(code);
    if (problem) {
      setFieldErrors({ code: problem });
      return;
    }
    const outcome = await call((signal) => confirmVerificationCode(verifiedEmail, code, signal));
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
    setStep('profile');
  }

  async function submitProfile(event: FormEvent) {
    event.preventDefault();
    const trimmedNickname = nickname.trim();
    const problems: FieldMessages = {
      nickname: validateNickname(trimmedNickname),
      password: validatePassword(password),
      confirmation: validatePasswordConfirmation(password, confirmation),
    };
    if (problems.nickname || problems.password || problems.confirmation) {
      setFieldErrors(problems);
      return;
    }
    const outcome = await call((signal) =>
      register(
        { email: verifiedEmail, nickname: trimmedNickname, password, verificationToken: token },
        signal,
      ),
    );
    if (!outcome) return;
    if (outcome.status === 'ok') {
      setToken('');
      setPassword('');
      setConfirmation('');
      setEmail(outcome.data.email); // show the address as the server stored it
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
    if (outcome.status === 'rejected' && outcome.code === 'AUTH_EMAIL_ALREADY_REGISTERED') {
      setToken('');
      setStep('email');
      setNotice(outcome.message);
      return;
    }
    showRejection(outcome);
  }

  function changeEmail() {
    pending.current?.abort();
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
        <h2>가입이 완료되었습니다</h2>
        <p role="status">
          {verifiedEmail} 계정이 만들어졌습니다. 로그인과 계정 관리는 후속 기능에서 제공합니다.
        </p>
        <Action to="/">대시보드로 이동</Action>
      </section>
    );
  }

  if (step === 'profile') {
    return (
      <section className="panel auth-form">
        <h2>회원 정보 입력</h2>
        <p>{verifiedEmail} 인증을 마쳤습니다. 닉네임과 비밀번호를 입력해 가입을 마무리하세요.</p>
        <form noValidate onSubmit={(event) => void submitProfile(event)}>
          <Field id="signup-nickname" label="닉네임 (2~20자)" error={fieldErrors.nickname}>
            <input
              id="signup-nickname"
              type="text"
              autoComplete="nickname"
              autoFocus
              value={nickname}
              disabled={submitting}
              aria-invalid={fieldErrors.nickname ? true : undefined}
              aria-describedby={fieldErrors.nickname ? 'signup-nickname-error' : undefined}
              onChange={(event) => setNickname(event.target.value)}
            />
          </Field>
          <Field
            id="signup-password"
            label="비밀번호 (8~64자, 영문자와 숫자 포함)"
            error={fieldErrors.password}
          >
            <input
              id="signup-password"
              type="password"
              autoComplete="new-password"
              value={password}
              disabled={submitting}
              aria-invalid={fieldErrors.password ? true : undefined}
              aria-describedby={fieldErrors.password ? 'signup-password-error' : undefined}
              onChange={(event) => setPassword(event.target.value)}
            />
          </Field>
          <Field id="signup-confirmation" label="비밀번호 확인" error={fieldErrors.confirmation}>
            <input
              id="signup-confirmation"
              type="password"
              autoComplete="new-password"
              value={confirmation}
              disabled={submitting}
              aria-invalid={fieldErrors.confirmation ? true : undefined}
              aria-describedby={fieldErrors.confirmation ? 'signup-confirmation-error' : undefined}
              onChange={(event) => setConfirmation(event.target.value)}
            />
          </Field>
          {notices}
          <button type="submit" disabled={submitting}>
            {submitting ? '가입 중…' : '가입하기'}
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
          <Field id="signup-code" label="인증번호" error={fieldErrors.code}>
            <input
              id="signup-code"
              type="text"
              inputMode="numeric"
              autoComplete="one-time-code"
              maxLength={CODE_LENGTH}
              autoFocus
              value={code}
              disabled={submitting}
              aria-invalid={fieldErrors.code ? true : undefined}
              aria-describedby={fieldErrors.code ? 'signup-code-error' : undefined}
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
      <h2>이메일로 가입</h2>
      <p>이메일 소유를 확인하기 위해 6자리 인증번호를 보내 드립니다.</p>
      <form noValidate onSubmit={(event) => void sendCode(event)}>
        <Field id="signup-email" label="이메일" error={fieldErrors.email}>
          <input
            id="signup-email"
            type="text"
            inputMode="email"
            autoComplete="email"
            autoFocus
            value={email}
            disabled={submitting}
            aria-invalid={fieldErrors.email ? true : undefined}
            aria-describedby={fieldErrors.email ? 'signup-email-error' : undefined}
            onChange={(event) => setEmail(event.target.value)}
          />
        </Field>
        {notices}
        <button type="submit" disabled={submitting}>
          {submitting ? '보내는 중…' : '인증번호 받기'}
        </button>
      </form>
    </section>
  );
}
