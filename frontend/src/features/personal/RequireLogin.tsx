import { Fragment, type ReactNode } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useAuth } from '../auth/index';

// Personal data belongs to an account, so its screens open only for a signed-in user and say so otherwise.
export function RequireLogin({ title, children }: { title: string; children: ReactNode }) {
  const { auth, refresh } = useAuth();
  // Keyed by the account: when another tab signs in as someone else, nothing of the previous account's screen
  // (its lists, its half-filled forms, its requests on the way) carries over to the new one.
  if (auth.status === 'signedIn') return <Fragment key={auth.user.id}>{children}</Fragment>;
  if (auth.status === 'checking') {
    return (
      <Card title={title}>
        <p role="status">로그인 상태를 확인하는 중입니다.</p>
      </Card>
    );
  }
  if (auth.status === 'unavailable') {
    return (
      <Card title={title}>
        <p role="alert">로그인 상태를 확인하지 못했습니다.</p>
        <button type="button" onClick={refresh}>
          다시 확인
        </button>
      </Card>
    );
  }
  return (
    <Card title={title}>
      <p role="status">로그인하면 내 정보를 저장하고 볼 수 있습니다.</p>
      <div className="actions">
        <Action to="/login">로그인</Action>
        <Action to="/signup">이메일로 회원가입</Action>
      </div>
    </Card>
  );
}
