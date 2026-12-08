import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Action } from '../../shared/Panel';
import { useFreshAuth } from './AuthContext';
import { Field } from './Field';
import { login } from './sessionApi';

type FieldMessages = Partial<Record<'email' | 'password', string>>;

const GENERAL_FAILURE = '로그인하지 못했습니다. 잠시 후 다시 시도해 주세요.';

export default function Login() {
  const { auth, signedIn } = useFreshAuth();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [rememberMe, setRememberMe] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<FieldMessages>({});
  const [notice, setNotice] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const pending = useRef<AbortController | null>(null);

  useEffect(() => () => pending.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    const problems: FieldMessages = {};
    if (!email.trim()) problems.email = '이메일을 입력해 주세요.';
    if (!password) problems.password = '비밀번호를 입력해 주세요.';
    setFieldErrors(problems);
    setNotice('');
    if (Object.keys(problems).length > 0) return;

    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setSubmitting(true);
    try {
      const outcome = await login({ email: email.trim(), password, rememberMe }, controller.signal);
      if (outcome.status === 'ok') {
        signedIn(outcome.data);
        window.location.hash = '#/';
        return;
      }
      if (outcome.status === 'failed') {
        setNotice(outcome.message ?? GENERAL_FAILURE);
        return;
      }
      const fields: FieldMessages = {};
      for (const { field, message } of outcome.errors) {
        if ((field === 'email' || field === 'password') && !fields[field]) fields[field] = message;
      }
      setFieldErrors(fields);
      setNotice(Object.keys(fields).length > 0 ? '' : outcome.message);
    } catch {
      if (!controller.signal.aborted) setNotice(GENERAL_FAILURE);
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setSubmitting(false);
      }
    }
  }

  if (auth.status === 'signedIn') {
    return (
      <section className="panel auth-form">
        <h2>이미 로그인했습니다</h2>
        <p>{auth.user.nickname} 계정으로 로그인한 상태입니다.</p>
        <Action to="/settings/account">계정 관리로 이동</Action>
      </section>
    );
  }

  return (
    <section className="panel auth-form">
      <h2>이메일로 로그인</h2>
      <form noValidate onSubmit={(event) => void submit(event)}>
        <Field id="login-email" label="이메일" error={fieldErrors.email}>
          <input
            id="login-email"
            type="email"
            autoComplete="username"
            value={email}
            disabled={submitting}
            aria-invalid={fieldErrors.email ? true : undefined}
            aria-describedby={fieldErrors.email ? 'login-email-error' : undefined}
            onChange={(event) => setEmail(event.target.value)}
          />
        </Field>
        <Field id="login-password" label="비밀번호" error={fieldErrors.password}>
          <input
            id="login-password"
            type="password"
            autoComplete="current-password"
            value={password}
            disabled={submitting}
            aria-invalid={fieldErrors.password ? true : undefined}
            aria-describedby={fieldErrors.password ? 'login-password-error' : undefined}
            onChange={(event) => setPassword(event.target.value)}
          />
        </Field>
        <label className="auth-check">
          <input
            type="checkbox"
            checked={rememberMe}
            disabled={submitting}
            onChange={(event) => setRememberMe(event.target.checked)}
          />
          로그인 유지 (14일, 공용 기기에서는 사용하지 마세요)
        </label>
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? '로그인 중…' : '로그인'}
        </button>
      </form>
      <p>
        계정이 없으면 <a href="#/signup">이메일로 회원가입</a>하세요.
      </p>
      <p>
        비밀번호가 기억나지 않으면 <a href="#/password-reset">비밀번호 재설정</a>을 이용하세요.
      </p>
    </section>
  );
}
