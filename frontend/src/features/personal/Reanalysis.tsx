import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Action, Card } from '../../shared/Panel';
import { defaultPeriod } from '../analysis/conditionsModel';
import { useAuth } from '../auth/index';
import { Field } from '../auth/Field';
import { analyze, decide, loadPending, type Reanalysis as Saved } from './historyApi';
import { listPortfolios, type Portfolio } from './portfolioApi';
import { PROFILE_LABELS, ReanalysisView } from './ReanalysisView';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';

const TITLE = '투자 계획 재분석';

export default function Reanalysis({ id }: { id: string | null }) {
  return (
    <RequireLogin title={TITLE}>
      <Plans id={id} />
    </RequireLogin>
  );
}

function Plans({ id }: { id: string | null }) {
  const { state, reload } = useResource(listPortfolios);
  const [chosen, setChosen] = useState(id);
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
        <p role="alert">포트폴리오를 불러오지 못했습니다.</p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  const plans = state.data.portfolios.filter((item) => item.kind === 'PLAN');
  if (plans.length === 0) {
    return (
      <Card title={TITLE}>
        <p>재분석할 투자 계획이 없습니다. 목표 비중을 저장한 투자 계획이 필요합니다.</p>
        <Action to="/portfolios/plan">투자 계획 저장</Action>
      </Card>
    );
  }
  const plan = plans.find((item) => item.id === chosen) ?? plans[0];
  return (
    <>
      <Card title={TITLE}>
        <p>
          저장해 둔 목표 비중을 최신 시장 데이터로 다시 평가합니다. 결과를 승인하기 전에는 목표
          비중이 바뀌지 않으며 매매는 자동으로 이루어지지 않습니다. 재분석은 목표 비중 자체를
          평가하는 것이고, 목표를 유지한 채 현재 보유를 맞추는 일은{' '}
          <a href="#/portfolios/rebalancing">리밸런싱</a>에서 합니다.
        </p>
        <label>
          재분석할 투자 계획
          <select value={plan.id} onChange={(event) => setChosen(event.target.value)}>
            {plans.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name}
              </option>
            ))}
          </select>
        </label>
      </Card>
      <Analyzer key={plan.id} plan={plan} />
    </>
  );
}

function Analyzer({ plan }: { plan: Portfolio }) {
  const { signedOut } = useAuth();
  const load = useCallback((signal: AbortSignal) => loadPending(plan.id, signal), [plan.id]);
  const pending = useResource(load);
  const [period, setPeriod] = useState(defaultPeriod);
  const [result, setResult] = useState<Saved | null>(null);
  const [decided, setDecided] = useState<{ message: string; portfolio: Portfolio } | null>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const controller = useRef<AbortController | null>(null);
  useEffect(() => () => controller.current?.abort(), []);

  const saved = pending.state.status === 'ready' ? pending.state.data.reanalysis : null;
  const shown = result ?? (decided ? null : saved);

  async function run(event: FormEvent) {
    event.preventDefault();
    controller.current?.abort();
    const current = new AbortController();
    controller.current = current;
    setBusy(true);
    setNotice('');
    setDecided(null);
    try {
      const outcome = await analyze(plan.id, period, current.signal);
      if (outcome.status === 'ok') setResult(outcome.data);
      else if (outcome.status === 'signedOut') signedOut();
      else
        setNotice(
          outcome.status === 'rejected'
            ? outcome.message
            : '재분석하지 못했습니다. 잠시 후 다시 시도해 주세요.',
        );
    } catch {
      if (!current.signal.aborted) setNotice('재분석하지 못했습니다. 잠시 후 다시 시도해 주세요.');
    } finally {
      if (controller.current === current) setBusy(false);
    }
  }

  async function decideOn(
    reanalysis: Saved,
    decision: { decision: 'APPROVE'; profile: string } | { decision: 'REJECT' },
  ) {
    setBusy(true);
    setNotice('');
    try {
      const outcome = await decide(plan.id, reanalysis.id, decision, new AbortController().signal);
      if (outcome.status === 'ok') {
        setResult(null);
        setDecided({
          portfolio: outcome.data.portfolio,
          message:
            decision.decision === 'APPROVE'
              ? `${PROFILE_LABELS[decision.profile]} 추천을 승인해 목표 비중을 바꿨습니다. 변경 이력에 남았습니다.`
              : '목표 비중을 바꾸지 않고 그대로 유지했습니다.',
        });
        pending.reload();
      } else if (outcome.status === 'signedOut') signedOut();
      else
        setNotice(
          outcome.status === 'rejected'
            ? outcome.message
            : '결정을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.',
        );
    } catch {
      setNotice('결정을 저장하지 못했습니다. 잠시 후 다시 시도해 주세요.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <Card title={`${plan.name} 재분석`}>
        <p>
          현재 목표 비중:{' '}
          {plan.items.map((item) => `${item.symbol} ${item.targetWeightPercent ?? 0}%`).join(', ')}
        </p>
        <form className="auth-form" onSubmit={(event) => void run(event)} noValidate>
          <Field id="reanalysis-start" label="분석 시작일" error={undefined}>
            <input
              id="reanalysis-start"
              type="date"
              value={period.startDate}
              onChange={(event) => setPeriod({ ...period, startDate: event.target.value })}
            />
          </Field>
          <Field id="reanalysis-end" label="분석 종료일" error={undefined}>
            <input
              id="reanalysis-end"
              type="date"
              value={period.endDate}
              onChange={(event) => setPeriod({ ...period, endDate: event.target.value })}
            />
          </Field>
          <div className="actions">
            <button type="submit" disabled={busy}>
              {busy ? '재분석하는 중…' : '재분석 실행'}
            </button>
            <Action to={`/portfolios/history?id=${plan.id}`}>변경 이력</Action>
          </div>
        </form>
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        {decided && <p role="status">{decided.message}</p>}
        {pending.state.status === 'failed' && !shown && (
          <p role="alert">결정을 기다리는 재분석을 확인하지 못했습니다.</p>
        )}
      </Card>
      {shown && shown.status === 'PENDING' && (
        <ReanalysisView
          reanalysis={shown}
          busy={busy}
          onDecide={(decision) => void decideOn(shown, decision)}
        />
      )}
    </>
  );
}
