import { useEffect, useRef, useState } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useFreshAuth } from './AuthContext';
import { logout } from './sessionApi';

const LOGOUT_FAILURE = '로그아웃하지 못했습니다. 잠시 후 다시 시도해 주세요.';

// The signed-in account with sign-out on this device or on every device, or the way in when signed out.
export function AccountPanel() {
  const { auth, signedOut, refresh } = useFreshAuth();
  const [submitting, setSubmitting] = useState(false);
  const [notice, setNotice] = useState('');
  const [info, setInfo] = useState('');
  const pending = useRef<AbortController | null>(null);

  useEffect(() => () => pending.current?.abort(), []);

  async function end(everywhere: boolean) {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setSubmitting(true);
    setNotice('');
    setInfo('');
    try {
      if ((await logout(everywhere, controller.signal)) === 'ok') {
        signedOut();
        setInfo(everywhere ? '모든 기기에서 로그아웃했습니다.' : '로그아웃했습니다.');
      } else {
        setNotice(LOGOUT_FAILURE);
      }
    } catch {
      if (!controller.signal.aborted) setNotice(LOGOUT_FAILURE);
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setSubmitting(false);
      }
    }
  }

  if (auth.status === 'checking') {
    return (
      <Card title="계정">
        <p role="status">로그인 상태를 확인하는 중입니다.</p>
      </Card>
    );
  }
  if (auth.status === 'unavailable') {
    return (
      <Card title="계정">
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
        {info ? (
          <p role="status">{info}</p>
        ) : (
          <p>로그인하면 개인 데이터를 저장하고 관리할 수 있습니다.</p>
        )}
        <div className="actions">
          <Action to="/login">로그인</Action>
          <Action to="/signup">이메일로 회원가입</Action>
        </div>
      </Card>
    );
  }
  return (
    <Card title="계정">
      <p>
        <strong>{auth.user.nickname}</strong> ({auth.user.email}) 계정으로 로그인했습니다.
      </p>
      {notice && (
        <p role="alert" className="field-error">
          {notice}
        </p>
      )}
      <div className="actions">
        <Action to="/settings/account">계정 관리</Action>
        <button type="button" disabled={submitting} onClick={() => void end(false)}>
          로그아웃
        </button>
        <button
          type="button"
          className="secondary-button"
          disabled={submitting}
          onClick={() => void end(true)}
        >
          모든 기기에서 로그아웃
        </button>
      </div>
    </Card>
  );
}
