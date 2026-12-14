import { Action, Card } from '../../shared/Panel';
import { readDriftAlerts } from './rebalancingApi';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';

export default function DriftAlerts() {
  return (
    <RequireLogin title="알림">
      <CurrentAlerts />
    </RequireLogin>
  );
}

function CurrentAlerts() {
  const { state, reload } = useResource(readDriftAlerts);
  return (
    <Card title="목표 비중 이탈 알림">
      {state.status === 'loading' && <p role="status">현재 비중을 확인하는 중입니다.</p>}
      {state.status === 'failed' && <p role="alert">현재 비중을 확인하지 못했습니다.</p>}
      {state.status === 'rejected' && <p role="alert">{state.message}</p>}
      {state.status === 'ready' && (
        <>
          {state.data.asOf && <p>{state.data.asOf} 종가 기준입니다.</p>}
          {state.data.unavailablePortfolios.length > 0 && (
            <p role="alert">
              최신 종가로 비중을 확인하지 못한 실제 투자는{' '}
              {state.data.unavailablePortfolios.join(', ')}입니다.
            </p>
          )}
          {state.data.notices.length === 0 && (
            <p>
              {state.data.asOf ? '확인된 비중 이탈이 없습니다.' : '저장된 허용 범위가 없습니다.'}
            </p>
          )}
          {state.data.notices.length > 0 && (
            <div className="table-scroll" tabIndex={0}>
              <table aria-label="현재 목표 비중 이탈">
                <thead>
                  <tr>
                    <th scope="col">실제 투자</th>
                    <th scope="col">목표 계획</th>
                    <th scope="col">종목</th>
                    <th scope="col">현재</th>
                    <th scope="col">목표</th>
                    <th scope="col">허용 범위</th>
                  </tr>
                </thead>
                <tbody>
                  {state.data.notices.map((alert) => (
                    <tr key={JSON.stringify([alert.actualId, alert.planName, alert.symbol])}>
                      <td>{alert.actualName}</td>
                      <td>{alert.planName}</td>
                      <th scope="row">{alert.symbol}</th>
                      <td>{alert.currentWeight}%</td>
                      <td>{alert.targetWeight}%</td>
                      <td>
                        {alert.lower}% ~ {alert.upper}%
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
      <div className="actions">
        <Action to="/portfolios/rebalancing">리밸런싱 및 허용 범위 설정</Action>
        <button type="button" onClick={reload} disabled={state.status === 'loading'}>
          알림 새로고침
        </button>
      </div>
    </Card>
  );
}
