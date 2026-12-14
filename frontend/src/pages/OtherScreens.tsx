import { AccountPanel } from '../features/auth/index';
import { Action, Card } from '../shared/Panel';

export function Settings() {
  return (
    <>
      <AccountPanel />
      <Card title="환경 설정">
        <Action to="/portfolios/rebalancing">목표 비중 이탈 허용 범위 설정</Action>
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
