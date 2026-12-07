import { Action, Card } from '../shared/Panel';

export function Dashboard() {
  return (
    <>
      <section className="hero">
        <h2>종목을 살펴보고 투자 조합을 검토하세요</h2>
        <p>
          관심 있는 종목에서 출발해 분석 조건을 확인하고, 투자 계획과 보유 자산 관리 화면까지 탐색할
          수 있습니다.
        </p>
        <Action to="/market">시장·종목 둘러보기</Action>
      </section>
      <div className="cards">
        <Card title="시장">
          <p>시세 연결 전입니다.</p>
          <a href="#/market">예시 종목 보기</a>
        </Card>
        <Card title="자산">
          <p>표시할 보유 자산이 없습니다.</p>
          <a href="#/portfolios">내 포트폴리오 보기</a>
        </Card>
        <Card title="알림">
          <p>표시할 알림이 없습니다.</p>
          <a href="#/alerts">알림 보기</a>
        </Card>
      </div>
    </>
  );
}
