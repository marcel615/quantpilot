import { AccountPanel } from '../features/auth/index';
import { Action, Card } from '../shared/Panel';

export function Alerts() {
  return (
    <Card title="표시할 알림이 없습니다">
      <p>목표 비중 이탈 알림은 연결 전입니다.</p>
    </Card>
  );
}

export function Settings() {
  return (
    <>
      <AccountPanel />
      <Card title="환경 설정">
        <p>알림 설정은 연결 전입니다.</p>
      </Card>
    </>
  );
}

export function NotFound() {
  return (
    <Card title="주소를 확인하세요">
      <Action to="/">대시보드로 돌아가기</Action>
    </Card>
  );
}
