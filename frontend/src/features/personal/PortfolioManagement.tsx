import { Action, Card } from '../../shared/Panel';
import { InclusionComparison } from './InclusionComparison';
import { loadPerformance } from './portfolioApi';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';
import { ValuationView } from './ValuationView';

const TITLE = '성과·비중 관리';

export default function PortfolioManagement() {
  return (
    <RequireLogin title={TITLE}>
      <Management />
    </RequireLogin>
  );
}

function Management() {
  const { state, reload } = useResource(loadPerformance);
  if (state.status === 'loading') {
    return (
      <Card title={TITLE}>
        <p role="status">보유 자산의 가격을 불러와 평가하는 중입니다.</p>
      </Card>
    );
  }
  if (state.status !== 'ready') {
    return (
      <Card title={TITLE}>
        <p role="alert">
          {state.status === 'rejected'
            ? state.message
            : '성과를 계산하지 못했습니다. 가격 데이터 조회에 실패했을 수 있습니다.'}
        </p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  const { asOf, consolidated, portfolios } = state.data;
  if (consolidated === null || consolidated === undefined || portfolios.length === 0) {
    return (
      <Card title="평가할 실제 투자가 없습니다">
        <p>보유 종목의 수량과 평균 매입가를 등록하면 성과와 비중을 볼 수 있습니다.</p>
        <div className="actions">
          <Action to="/portfolios/holdings">보유 자산 등록</Action>
          <Action to="/portfolios">내 포트폴리오</Action>
        </div>
      </Card>
    );
  }
  return (
    <>
      <Card title="통합 성과">
        <p className="market-note">
          {asOf} 종가(가장 최근에 마감한 거래일) 기준입니다. 실제 투자 {portfolios.length}개를
          종목별로 합쳐 같은 종목을 두 번 세지 않으며, 투자 계획은 포함하지 않습니다. 평가손익은
          아직 매도하지 않은 미실현 손익이고 수수료·세금·환율·배당은 반영하지 않습니다.
        </p>
        <ValuationView valuation={consolidated} label="통합" />
      </Card>
      {portfolios.map((portfolio) => (
        <Card title={portfolio.name} key={portfolio.id}>
          <ValuationView valuation={portfolio} label={portfolio.name} />
        </Card>
      ))}
      {consolidated.unpriced.length > 0 ? (
        <Card title="계좌 전체 편입 전후 비교">
          <p role="status">
            가격 데이터가 없는 종목({consolidated.unpriced.join(', ')})이 있어 현재 비중을 정할 수
            없으므로 편입 전후 비교를 할 수 없습니다.
          </p>
        </Card>
      ) : (
        <InclusionComparison />
      )}
      <div className="actions">
        <Action to="/portfolios/rebalancing">리밸런싱 조정안 및 비중 이탈 설정</Action>
        <button type="button" className="secondary-button" onClick={reload}>
          성과 다시 불러오기
        </button>
        <Action to="/portfolios">내 포트폴리오 돌아가기</Action>
      </div>
    </>
  );
}
