import { Action, Card } from '../components/Panel';
import type { SymbolProps } from '../exampleSymbols';
import type { RouteDestination } from '../routes';

export function Analysis({ symbol }: SymbolProps) {
  const comparePath: RouteDestination = symbol ? `/analysis/compare?symbol=${symbol}` : '/analysis/compare';

  return (
    <Card title="분석 대상 및 조건">
      <dl>
        <div><dt>분석 대상</dt><dd>{symbol ? symbol + ' · 예시 종목' : '선택한 종목이 없습니다.'}</dd></div>
        <div><dt>분석 기간</dt><dd>설정 기능 연결 전</dd></div>
        <div><dt>위험 목표 및 비중</dt><dd>설정 기능 연결 전</dd></div>
      </dl>
      <div className="actions">
        <Action to={comparePath}>투자 성향별 비교 화면 보기</Action>
        <a href="#/market">종목 선택</a>
        <a href="#/analysis/demo">합성 분석 예제</a>
      </div>
    </Card>
  );
}

export function Compare({ symbol }: SymbolProps) {
  return (
    <>
      <p className="intro">{symbol && symbol + ' · '}비교 화면 예시입니다. 추천 조합과 성과 지표는 분석 기능 연결 후 표시됩니다.</p>
      <div className="cards">
        <Card title="수익 추구형"><p>수익성을 우선해 검토하는 조합입니다.</p></Card>
        <Card title="균형형"><p>수익성과 하락 방어력을 함께 검토하는 조합입니다.</p></Card>
        <Card title="안정 추구형"><p>하락 위험 감소를 우선해 검토하는 조합입니다.</p></Card>
      </div>
      <div className="actions">
        <Action to="/portfolios/plan">투자 계획 저장 화면 보기</Action>
        <a href={symbol ? '#/analysis?symbol=' + symbol : '#/analysis'}>분석 조건으로 돌아가기</a>
      </div>
    </>
  );
}
