import { Fragment, useState, type FormEvent } from 'react';
import { Action, Card } from '../../shared/Panel';
import { changeNickname, changePassword, withdraw } from './accountApi';
import { useAuth, useFreshAuth } from './AuthContext';
import { Field } from './Field';
import { splitFieldErrors } from './fieldErrors';
import type { CurrentUser } from './sessionApi';
import { validateNickname, validatePassword, validatePasswordConfirmation } from './signUpModel';
import { useSubmission } from './useSubmission';

const GENERAL_FAILURE = '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

// The signed-in user's own account: the profile, the nickname, the password and the withdrawal.
export default function Account() {
  const { auth, refresh } = useFreshAuth();
  // The withdrawal signs the user out, so its result is shown instead of the signed-out screen.
  const [withdrawn, setWithdrawn] = useState(false);
  // Shown above the forms of the account the session turned out to have, after a request named another one.
  const [accountChanged, setAccountChanged] = useState('');

  // A user who signs in later (e.g. in another tab) sees their own account, not the result of the withdrawal.
  if (withdrawn && auth.status === 'signedIn') setWithdrawn(false);

  // The server found that the session belongs to another account than the one on screen, so the forms of the old
  // account are taken away at once and the login state is checked again, showing the check and its failure.
  function onAccountChanged(message: string) {
    setAccountChanged(message);
    refresh();
  }
  const changedNotice = accountChanged && (
    <p role="alert" className="field-error">
      {accountChanged}
    </p>
  );

  if (withdrawn) {
    return (
      <Card title="회원 탈퇴 완료">
        <p role="status">
          탈퇴가 완료되었습니다. 계정과 개인 데이터를 삭제했고 모든 기기에서 로그아웃되었습니다.
        </p>
        <p>같은 이메일로 다시 가입할 수 있습니다.</p>
        <div className="actions">
          <Action to="/">대시보드로 이동</Action>
          <Action to="/signup">이메일로 회원가입</Action>
        </div>
      </Card>
    );
  }
  if (auth.status === 'checking') {
    return (
      <Card title="계정">
        {changedNotice}
        <p role="status">로그인 상태를 확인하는 중입니다.</p>
      </Card>
    );
  }
  if (auth.status === 'unavailable') {
    return (
      <Card title="계정">
        {changedNotice}
        <p role="alert">로그인 상태를 확인하지 못했습니다.</p>
        <button type="button" onClick={refresh}>
          다시 확인
        </button>
      </Card>
    );
  }
  if (auth.status === 'signedOut') {
    return (
      <Card title="계정">
        {changedNotice}
        <p>로그인하면 내 정보를 확인하고 바꿀 수 있습니다.</p>
        <div className="actions">
          <Action to="/login">로그인</Action>
          <Action to="/signup">이메일로 회원가입</Action>
        </div>
      </Card>
    );
  }
  return (
    <>
      {changedNotice && <div className="panel">{changedNotice}</div>}
      {/* Keyed by the user, so a session that changed to another user (e.g. in another tab) starts with empty forms
          instead of the inputs and confirmation of the previous user. */}
      <Fragment key={auth.user.id}>
        <NicknameForm user={auth.user} />
        <PasswordForm />
        <WithdrawalForm
          userId={auth.user.id}
          onWithdrawn={() => setWithdrawn(true)}
          onAccountChanged={onAccountChanged}
        />
      </Fragment>
    </>
  );
}

function NicknameForm({ user }: { user: CurrentUser }) {
  const { signedIn, signedOut } = useAuth();
  const { submitting, run } = useSubmission();
  const [nickname, setNickname] = useState(user.nickname);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [info, setInfo] = useState('');

  async function submit(event: FormEvent) {
    event.preventDefault();
    const trimmed = nickname.trim();
    const problem = validateNickname(trimmed);
    setInfo('');
    setNotice('');
    setError(problem ?? '');
    if (problem) return;
    const outcome = await run((signal) => changeNickname(trimmed, signal));
    if (!outcome) return;
    if (outcome.status === 'ok') {
      signedIn(outcome.data);
      setNickname(outcome.data.nickname);
      setInfo('닉네임을 변경했습니다.');
      return;
    }
    if (outcome.status === 'rejected' && outcome.code === 'AUTH_REQUIRED') {
      signedOut();
      return;
    }
    if (outcome.status === 'failed') {
      setNotice(outcome.message ?? GENERAL_FAILURE);
      return;
    }
    const { fields, rest } = splitFieldErrors(outcome.errors, ['nickname'] as const);
    setError(fields.nickname ?? '');
    setNotice(fields.nickname && rest.length === 0 ? '' : (rest[0] ?? outcome.message));
  }

  return (
    <section className="panel auth-form">
      <h2>내 정보</h2>
      <p>
        이메일 <strong>{user.email}</strong> (변경할 수 없습니다)
      </p>
      <form noValidate onSubmit={(event) => void submit(event)}>
        <Field id="account-nickname" label="닉네임 (2~20자)" error={error}>
          <input
            id="account-nickname"
            type="text"
            autoComplete="nickname"
            value={nickname}
            disabled={submitting}
            aria-invalid={error ? true : undefined}
            aria-describedby={error ? 'account-nickname-error' : undefined}
            onChange={(event) => setNickname(event.target.value)}
          />
        </Field>
        {info && <p role="status">{info}</p>}
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? '변경 중…' : '닉네임 변경'}
        </button>
      </form>
    </section>
  );
}

type PasswordFields = Partial<Record<'currentPassword' | 'newPassword' | 'confirmation', string>>;
const PASSWORD_FIELDS = ['currentPassword', 'newPassword'] as const;

function PasswordForm() {
  const { signedOut } = useAuth();
  const { submitting, run } = useSubmission();
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [errors, setErrors] = useState<PasswordFields>({});
  const [notice, setNotice] = useState('');
  const [info, setInfo] = useState('');

  async function submit(event: FormEvent) {
    event.preventDefault();
    const problems: PasswordFields = {
      currentPassword: currentPassword === '' ? '현재 비밀번호를 입력해 주세요.' : undefined,
      newPassword: validatePassword(newPassword),
      confirmation: validatePasswordConfirmation(newPassword, confirmation),
    };
    setInfo('');
    setNotice('');
    setErrors(problems);
    if (problems.currentPassword || problems.newPassword || problems.confirmation) return;
    const outcome = await run((signal) => changePassword({ currentPassword, newPassword }, signal));
    if (!outcome) return;
    if (outcome.status === 'ok') {
      setCurrentPassword('');
      setNewPassword('');
      setConfirmation('');
      setErrors({});
      setInfo('비밀번호를 변경했습니다. 다른 기기에서는 로그아웃되었습니다.');
      return;
    }
    if (outcome.status === 'rejected' && outcome.code === 'AUTH_REQUIRED') {
      signedOut();
      return;
    }
    if (outcome.status === 'failed') {
      setNotice(outcome.message ?? GENERAL_FAILURE);
      return;
    }
    if (outcome.code === 'AUTH_CURRENT_PASSWORD_INVALID') {
      setErrors({ currentPassword: outcome.message });
      return;
    }
    const { fields, rest } = splitFieldErrors(outcome.errors, PASSWORD_FIELDS);
    setErrors(fields);
    setNotice(
      Object.keys(fields).length > 0 && rest.length === 0 ? '' : (rest[0] ?? outcome.message),
    );
  }

  return (
    <section className="panel auth-form">
      <h2>비밀번호 변경</h2>
      <p>변경하면 이 기기를 뺀 모든 기기에서 로그아웃됩니다.</p>
      <form noValidate onSubmit={(event) => void submit(event)}>
        <Field id="account-current-password" label="현재 비밀번호" error={errors.currentPassword}>
          <input
            id="account-current-password"
            type="password"
            autoComplete="current-password"
            value={currentPassword}
            disabled={submitting}
            aria-invalid={errors.currentPassword ? true : undefined}
            aria-describedby={errors.currentPassword ? 'account-current-password-error' : undefined}
            onChange={(event) => setCurrentPassword(event.target.value)}
          />
        </Field>
        <Field
          id="account-new-password"
          label="새 비밀번호 (8~64자, 영문자와 숫자 포함)"
          error={errors.newPassword}
        >
          <input
            id="account-new-password"
            type="password"
            autoComplete="new-password"
            value={newPassword}
            disabled={submitting}
            aria-invalid={errors.newPassword ? true : undefined}
            aria-describedby={errors.newPassword ? 'account-new-password-error' : undefined}
            onChange={(event) => setNewPassword(event.target.value)}
          />
        </Field>
        <Field id="account-confirmation" label="새 비밀번호 확인" error={errors.confirmation}>
          <input
            id="account-confirmation"
            type="password"
            autoComplete="new-password"
            value={confirmation}
            disabled={submitting}
            aria-invalid={errors.confirmation ? true : undefined}
            aria-describedby={errors.confirmation ? 'account-confirmation-error' : undefined}
            onChange={(event) => setConfirmation(event.target.value)}
          />
        </Field>
        {info && <p role="status">{info}</p>}
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? '변경 중…' : '비밀번호 변경'}
        </button>
      </form>
      <p>
        현재 비밀번호가 기억나지 않으면 로그아웃한 뒤 <a href="#/password-reset">비밀번호 재설정</a>
        을 이용하세요.
      </p>
    </section>
  );
}

type WithdrawalFields = Partial<Record<'password' | 'agreed', string>>;

// The request names the account shown on screen; the server refuses it when the session has another account by now.
function WithdrawalForm({
  userId,
  onWithdrawn,
  onAccountChanged,
}: {
  userId: string;
  onWithdrawn: () => void;
  onAccountChanged: (message: string) => void;
}) {
  const { signedOut } = useAuth();
  const { submitting, run } = useSubmission();
  const [password, setPassword] = useState('');
  const [agreed, setAgreed] = useState(false);
  const [errors, setErrors] = useState<WithdrawalFields>({});
  const [notice, setNotice] = useState('');

  async function submit(event: FormEvent) {
    event.preventDefault();
    const problems: WithdrawalFields = {
      password: password === '' ? '현재 비밀번호를 입력해 주세요.' : undefined,
      agreed: agreed ? undefined : '탈퇴하면 되돌릴 수 없다는 안내를 확인해 주세요.',
    };
    setNotice('');
    setErrors(problems);
    if (problems.password || problems.agreed) return;
    const outcome = await run((signal) => withdraw({ userId, password }, signal));
    if (!outcome) return;
    if (outcome.status === 'ok') {
      onWithdrawn();
      signedOut();
      return;
    }
    if (outcome.status === 'rejected' && outcome.code === 'AUTH_REQUIRED') {
      signedOut();
      return;
    }
    if (outcome.status === 'failed') {
      setNotice(outcome.message ?? GENERAL_FAILURE);
      return;
    }
    if (outcome.code === 'AUTH_CURRENT_PASSWORD_INVALID') {
      setErrors({ password: outcome.message });
      return;
    }
    if (outcome.code === 'AUTH_ACCOUNT_MISMATCH') {
      onAccountChanged(outcome.message);
      return;
    }
    const { fields, rest } = splitFieldErrors(outcome.errors, ['password'] as const);
    setErrors(fields);
    setNotice(fields.password && rest.length === 0 ? '' : (rest[0] ?? outcome.message));
  }

  return (
    <section className="panel auth-form">
      <h2>회원 탈퇴</h2>
      <p>
        탈퇴하면 계정(이메일·닉네임·비밀번호)과 이 계정의 개인 데이터를 바로 삭제하며 되돌릴 수
        없습니다. 모든 기기에서 로그아웃되고, 같은 이메일로 다시 가입하면 새 계정이 됩니다.
      </p>
      <form noValidate onSubmit={(event) => void submit(event)}>
        <Field id="withdrawal-password" label="현재 비밀번호 (본인 확인)" error={errors.password}>
          <input
            id="withdrawal-password"
            type="password"
            autoComplete="current-password"
            value={password}
            disabled={submitting}
            aria-invalid={errors.password ? true : undefined}
            aria-describedby={errors.password ? 'withdrawal-password-error' : undefined}
            onChange={(event) => setPassword(event.target.value)}
          />
        </Field>
        <div>
          <label className="auth-check">
            <input
              type="checkbox"
              checked={agreed}
              disabled={submitting}
              aria-invalid={errors.agreed ? true : undefined}
              aria-describedby={errors.agreed ? 'withdrawal-agreed-error' : undefined}
              onChange={(event) => setAgreed(event.target.checked)}
            />
            계정과 개인 데이터가 삭제되며 되돌릴 수 없음을 확인했습니다
          </label>
          {errors.agreed && (
            <p id="withdrawal-agreed-error" role="alert" className="field-error">
              {errors.agreed}
            </p>
          )}
        </div>
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <button type="submit" className="danger-button" disabled={submitting}>
          {submitting ? '탈퇴 처리 중…' : '회원 탈퇴'}
        </button>
      </form>
    </section>
  );
}
