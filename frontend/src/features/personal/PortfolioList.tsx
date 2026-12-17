import { useState } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useAuth } from '../auth/index';
import { ConversionForm } from './ConversionForm';
import { deletePortfolio, listPortfolios, type Portfolio } from './portfolioApi';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';

const TITLE = '내 포트폴리오';
const GENERAL_FAILURE = '삭제하지 못했습니다. 잠시 후 다시 시도해 주세요.';

const weight = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const amount = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 8 });

function summary(portfolio: Portfolio) {
  return portfolio.items
    .map((item) =>
      portfolio.kind === 'PLAN'
        ? `${item.symbol} ${weight.format(item.targetWeightPercent ?? 0)}%`
        : `${item.symbol} ${amount.format(item.quantity ?? 0)}주`,
    )
    .join(', ');
}

export default function PortfolioList() {
  return (
    <RequireLogin title={TITLE}>
      <Portfolios />
    </RequireLogin>
  );
}

function Portfolios() {
  const { signedOut } = useAuth();
  const { state, reload } = useResource(listPortfolios);
  const [confirming, setConfirming] = useState<string | null>(null);
  const [converting, setConverting] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [converted, setConverted] = useState('');

  async function remove(id: string) {
    setBusy(true);
    setNotice('');
    try {
      const outcome = await deletePortfolio(id, new AbortController().signal);
      if (outcome.status === 'ok') {
        setConfirming(null);
        reload();
      } else if (outcome.status === 'signedOut') signedOut();
      else setNotice(outcome.status === 'rejected' ? outcome.message : GENERAL_FAILURE);
    } catch {
      setNotice(GENERAL_FAILURE);
    } finally {
      setBusy(false);
    }
  }

  if (state.status === 'loading') {
    return (
      <Card title={TITLE}>
        <p role="status">포트폴리오를 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (state.status !== 'ready') {
    return (
      <Card title={TITLE}>
        <p role="alert">
          {state.status === 'rejected' ? state.message : '포트폴리오를 불러오지 못했습니다.'}
        </p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }

  const plans = state.data.portfolios.filter((item) => item.kind === 'PLAN');
  const actuals = state.data.portfolios.filter((item) => item.kind === 'ACTUAL');
  const nameOf = (id: string) => state.data.portfolios.find((item) => item.id === id)?.name;

  function entry(portfolio: Portfolio) {
    const editPath =
      portfolio.kind === 'PLAN'
        ? (`/portfolios/plan?id=${portfolio.id}` as const)
        : (`/portfolios/holdings?id=${portfolio.id}` as const);
    return (
      <li key={portfolio.id} className="portfolio-entry">
        <strong>{portfolio.name}</strong>
        <span className="market-note">{summary(portfolio)}</span>
        {portfolio.kind === 'PLAN' && portfolio.convertedPortfolioId && (
          <span className="market-note">
            실제 투자 「{nameOf(portfolio.convertedPortfolioId) ?? '전환됨'}」으로 전환했습니다.
          </span>
        )}
        <div className="actions">
          <a className="secondary" href={'#' + editPath} aria-label={`${portfolio.name} 수정`}>
            수정
          </a>
          <a
            className="secondary"
            href={`#/portfolios/history?id=${portfolio.id}`}
            aria-label={`${portfolio.name} 변경 이력`}
          >
            변경 이력
          </a>
          {portfolio.kind === 'PLAN' && (
            <a
              className="secondary"
              href={`#/portfolios/reanalysis?id=${portfolio.id}`}
              aria-label={`${portfolio.name} 재분석`}
            >
              재분석
            </a>
          )}
          {portfolio.kind === 'PLAN' && !portfolio.convertedPortfolioId && (
            <button
              type="button"
              className="secondary-button"
              aria-label={`${portfolio.name} 실제 투자로 전환`}
              onClick={() => setConverting(converting === portfolio.id ? null : portfolio.id)}
            >
              실제 투자로 전환
            </button>
          )}
          {confirming === portfolio.id ? (
            <>
              <button
                type="button"
                className="danger-button"
                disabled={busy}
                onClick={() => void remove(portfolio.id)}
              >
                {portfolio.name} 삭제 확인
              </button>
              <button
                type="button"
                className="secondary-button"
                onClick={() => setConfirming(null)}
              >
                취소
              </button>
            </>
          ) : (
            <button
              type="button"
              className="secondary-button"
              aria-label={`${portfolio.name} 삭제`}
              onClick={() => {
                setConfirming(portfolio.id);
                setNotice('');
              }}
            >
              삭제
            </button>
          )}
        </div>
        {confirming === portfolio.id && (
          <p role="alert">
            삭제하면 되돌릴 수 없습니다.
            {portfolio.kind === 'ACTUAL' && ' 성과·비중 계산에서도 빠집니다.'}
          </p>
        )}
        {converting === portfolio.id && (
          <ConversionForm
            plan={portfolio}
            onCancel={() => setConverting(null)}
            onDone={(created) => {
              setConverting(null);
              setConverted(created.name);
              reload();
            }}
          />
        )}
      </li>
    );
  }

  return (
    <>
      {notice && (
        <p role="alert" className="field-error">
          {notice}
        </p>
      )}
      {converted && (
        <p role="status">
          「{converted}」 실제 투자를 만들었습니다. 성과·비중 관리 화면에서 확인할 수 있습니다.
        </p>
      )}
      <Card title="투자 계획">
        {plans.length === 0 ? (
          <p>저장된 투자 계획이 없습니다.</p>
        ) : (
          <ul className="portfolio-list">{plans.map(entry)}</ul>
        )}
        <Action to="/portfolios/plan">투자 계획 저장</Action>
      </Card>
      <Card title="실제 투자">
        {actuals.length === 0 ? (
          <p>등록된 실제 보유 자산이 없습니다.</p>
        ) : (
          <ul className="portfolio-list">{actuals.map(entry)}</ul>
        )}
        <Action to="/portfolios/holdings">보유 자산 등록</Action>
      </Card>
      <Card title="성과·비중 관리">
        <p>
          실제 투자의 평가 금액, 수익률, 비중과 집중도를 확인하고 계좌 전체의 편입 전후를
          비교합니다.
        </p>
        <Action to="/portfolios/management">성과·비중 보기</Action>
      </Card>
    </>
  );
}
