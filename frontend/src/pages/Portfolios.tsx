import { Action, Card } from '../shared/Panel';

export function Portfolios() {
  return (
    <div className="cards">
      <Card title="투자 계획">
        <p>저장된 투자 계획이 없습니다.</p>
        <a href="#/portfolios/plan">투자 계획 저장 화면 보기</a>
      </Card>
      <Card title="실제 투자">
        <p>등록된 실제 보유 자산이 없습니다.</p>
        <a href="#/portfolios/holdings">보유 자산 등록 화면 보기</a>
      </Card>
      <Card title="성과·비중 관리">
        <p>표시할 성과와 목표 비중이 없습니다.</p>
        <a href="#/portfolios/management">성과·리밸런싱 화면 보기</a>
      </Card>
    </div>
  );
}

export function InvestmentPlan() {
  return (
    <Card title="저장할 투자 계획">
      <p>저장 기능은 연결 전입니다. 등록 화면에서 실제 투자 관리의 다음 단계를 볼 수 있습니다.</p>
      <Action to="/portfolios/holdings">보유 자산 등록 화면 보기</Action>
    </Card>
  );
}

export function Holdings() {
  return (
    <Card title="등록할 보유 자산">
      <p>등록 기능은 연결 전입니다. 보유 수량과 매입 가격을 입력하는 단계입니다.</p>
      <Action to="/portfolios/management">성과·비중·리밸런싱 화면 보기</Action>
    </Card>
  );
}

export function PortfolioManagement() {
  return (
    <>
      <div className="cards">
        <Card title="성과">
          <p>보유 자산의 기간별 수익률을 확인하는 영역입니다.</p>
        </Card>
        <Card title="비중">
          <p>현재 비중과 목표 비중을 비교하는 영역입니다.</p>
        </Card>
        <Card title="리밸런싱">
          <p>목표 비중을 유지하기 위한 조정 결과를 확인하는 영역입니다.</p>
        </Card>
      </div>
      <p>보유 자산과 성과 데이터는 연결 전입니다.</p>
      <Action to="/portfolios">내 포트폴리오 돌아가기</Action>
    </>
  );
}
