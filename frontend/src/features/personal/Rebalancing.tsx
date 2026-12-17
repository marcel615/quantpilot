import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useAuth } from '../auth/index';
import type { Outcome } from './client';
import { listPortfolios, type Portfolio } from './portfolioApi';
import {
  compareRebalancing,
  readRanges,
  saveRanges,
  scenarioNames,
  type Report,
  type Tolerances,
} from './rebalancingApi';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';
import { money } from './ValuationView';

const TITLE = '포트폴리오 리밸런싱';
const USD_LIMIT = 1_000_000_000_000;
const weight = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const weightLabel = (value: number | null) => (value === null ? '—' : `${weight.format(value)}%`);

export default function Rebalancing() {
  return (
    <RequireLogin title={TITLE}>
      <RebalancingScreen />
    </RequireLogin>
  );
}

function RebalancingScreen() {
  const { state, reload } = useResource(listPortfolios);
  if (state.status !== 'ready') {
    return (
      <Card title={TITLE}>
        {state.status === 'loading' ? (
          <p role="status">포트폴리오를 불러오는 중입니다.</p>
        ) : (
          <>
            <p role="alert">
              {state.status === 'rejected' ? state.message : '포트폴리오를 불러오지 못했습니다.'}
            </p>
            <button type="button" onClick={reload}>
              다시 시도
            </button>
          </>
        )}
      </Card>
    );
  }
  const plans = state.data.portfolios.filter((item) => item.kind === 'PLAN');
  const actual = state.data.portfolios.filter((item) => item.kind === 'ACTUAL');
  if (!plans.length || !actual.length) {
    return (
      <Card title={TITLE}>
        <p>목표 비중이 담긴 투자 계획과 비교할 실제 투자가 각각 필요합니다.</p>
        <div className="actions">
          <Action to="/portfolios/plan">투자 계획 저장</Action>
          <Action to="/portfolios/holdings">실제 보유 자산 등록</Action>
        </div>
      </Card>
    );
  }
  return <Pairs actual={actual} plans={plans} />;
}

function Pairs({ actual, plans }: { actual: Portfolio[]; plans: Portfolio[] }) {
  const [actualId, setActualId] = useState(actual[0].id);
  const [planId, setPlanId] = useState('');
  const plan =
    plans.find((item) => item.id === planId) ??
    plans.find((item) => item.convertedPortfolioId === actualId) ??
    plans[0];
  return (
    <>
      <Card title={TITLE}>
        <div className="auth-form">
          <label>
            실제 투자
            <select value={actualId} onChange={(event) => setActualId(event.target.value)}>
              {actual.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </select>
          </label>
          <label>
            목표 투자 계획
            <select value={plan.id} onChange={(event) => setPlanId(event.target.value)}>
              {plans.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </select>
          </label>
        </div>
      </Card>
      <Comparison key={`${actualId}/${plan.id}`} actualId={actualId} planId={plan.id} />
      <RangeSettings key={`${plan.id}/${actualId}`} actualId={actualId} plan={plan} />
    </>
  );
}

function useRebalancingRequest() {
  const { signedOut } = useAuth();
  const pending = useRef<AbortController | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => () => pending.current?.abort(), []);

  async function run<T>(request: (signal: AbortSignal) => Promise<Outcome<T>>) {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setLoading(true);
    setError('');
    try {
      const response = await request(controller.signal);
      if (controller.signal.aborted) return;
      if (response.status === 'ok') return response.data;
      if (response.status === 'signedOut') signedOut();
      else if (response.status === 'rejected') {
        setError(response.errors.map((item) => item.message).join(' ') || response.message);
      } else setError('요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.');
    } catch {
      if (!controller.signal.aborted) {
        setError('요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.');
      }
    } finally {
      if (!controller.signal.aborted) setLoading(false);
    }
  }
  return { run, loading, error };
}

function Comparison({ actualId, planId }: { actualId: string; planId: string }) {
  const [contribution, setContribution] = useState('0');
  const [withdrawal, setWithdrawal] = useState('0');
  const [report, setReport] = useState<Report>();
  const { run, loading, error } = useRebalancingRequest();

  async function submit(event: FormEvent) {
    event.preventDefault();
    const amounts = { contribution: Number(contribution), withdrawal: Number(withdrawal) };
    setReport(undefined);
    setReport(await run((signal) => compareRebalancing(actualId, planId, amounts, signal)));
  }

  return (
    <Card title="조정안 비교">
      <form className="auth-form" onSubmit={(event) => void submit(event)}>
        <div className="scenario-row">
          <label>
            신규 투자금 (USD)
            <input
              type="number"
              min={0}
              max={USD_LIMIT}
              step="0.01"
              required
              disabled={loading}
              value={contribution}
              onChange={(event) => {
                setContribution(event.target.value);
                setReport(undefined);
              }}
            />
          </label>
          <label>
            확보할 현금 (USD)
            <input
              type="number"
              min={0}
              max={USD_LIMIT}
              step="0.01"
              required
              disabled={loading}
              value={withdrawal}
              onChange={(event) => {
                setWithdrawal(event.target.value);
                setReport(undefined);
              }}
            />
          </label>
        </div>
        <button type="submit" disabled={loading}>
          {loading ? '계산하는 중…' : '네 가지 조정안 비교'}
        </button>
      </form>
      {error && <p role="alert">{error}</p>}
      {report && <Results report={report} />}
      {report && (
        <p>
          조정안대로 실제로 거래했다면{' '}
          <a href={`#/portfolios/holdings?id=${actualId}&reason=REBALANCING`}>
            리밸런싱 반영으로 보유 수량 수정
          </a>
          을 눌러 저장하세요. 변경 이력에 남고, 나중에 조정 후 성과를 확인할 수 있습니다.
        </p>
      )}
    </Card>
  );
}

function Results({ report }: { report: Report }) {
  return (
    <div className="risk-analysis">
      <p className="market-note">
        {report.asOf} 기준으로 조회한 종가를 사용합니다. 달러 단위로 계산하며 소수점 매매를
        가정합니다. 거래 비용·세금·기존 현금 잔액은 계산에서 제외합니다. 결과는 예상 금액입니다.
      </p>
      {report.staleSymbols.length > 0 && (
        <p role="status">
          최신 거래일보다 앞선 종가를 사용한 종목은 {report.staleSymbols.join(', ')}입니다.
        </p>
      )}
      {report.scenarios.map((scenario) => (
        <section key={scenario.mode}>
          <h3>{scenarioNames[scenario.mode]}</h3>
          <p>
            {scenario.targetReached
              ? '목표 비중 달성'
              : '입력한 조건으로 목표 비중을 달성할 수 없습니다.'}
          </p>
          {scenario.mode === 'BUY_ONLY' && !scenario.targetReached && (
            <p>
              {scenario.additionalContribution === null
                ? '목표에 없는 보유 종목이 있어 신규 투자금만으로 정확한 목표 비중에 도달할 수 없습니다.'
                : `추가 필요 투자금 ${money(scenario.additionalContribution)}`}
            </p>
          )}
          {scenario.mode === 'WITHDRAW' && (
            <p>
              확보 가능 {money(scenario.cashRaised)} · 부족액 {money(scenario.cashShortfall)}
            </p>
          )}
          <div className="table-scroll" tabIndex={0}>
            <table aria-label={scenarioNames[scenario.mode]}>
              <thead>
                <tr>
                  <th scope="col">종목</th>
                  <th scope="col">현재</th>
                  <th scope="col">목표</th>
                  <th scope="col">조정 후</th>
                  <th scope="col">매수 금액</th>
                  <th scope="col">매도 금액</th>
                  <th scope="col">예상 실현 손익</th>
                </tr>
              </thead>
              <tbody>
                {scenario.rows.map((row) => (
                  <tr key={row.symbol}>
                    <th scope="row">{row.symbol}</th>
                    <td>{weightLabel(row.currentWeightPercent)}</td>
                    <td>{weightLabel(row.targetWeightPercent)}</td>
                    <td>{weightLabel(row.afterWeightPercent)}</td>
                    <td>{money(row.buyAmount)}</td>
                    <td>{money(row.sellAmount)}</td>
                    <td>{money(row.realizedPnl)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      ))}
    </div>
  );
}

function RangeSettings({ actualId, plan }: { actualId: string; plan: Portfolio }) {
  const load = useCallback(
    (signal: AbortSignal) => readRanges(actualId, plan.id, signal),
    [actualId, plan.id],
  );
  const { state, reload } = useResource(load);

  return (
    <Card title="목표 비중 이탈 허용 범위">
      <p>
        목표 비중의 위아래로 허용할 차이를 %p 단위로 입력하세요. 비워 두면 그 종목의 이탈을 알리지
        않습니다.
      </p>
      {state.status === 'loading' && <p role="status">허용 범위를 불러오는 중입니다.</p>}
      {state.status === 'ready' && (
        <RangeForm actualId={actualId} plan={plan} saved={state.data.tolerances} />
      )}
      {(state.status === 'failed' || state.status === 'rejected') && (
        <>
          <p role="alert">
            {state.status === 'rejected' ? state.message : '허용 범위를 불러오지 못했습니다.'}
          </p>
          <button type="button" onClick={reload}>
            다시 시도
          </button>
        </>
      )}
      <div className="actions">
        <Action to="/alerts">이탈 알림 확인</Action>
      </div>
    </Card>
  );
}

function RangeForm({
  actualId,
  plan,
  saved,
}: {
  actualId: string;
  plan: Portfolio;
  saved: Tolerances;
}) {
  const [inputs, setInputs] = useState(() =>
    Object.fromEntries(plan.items.map(({ symbol }) => [symbol, saved[symbol]?.toString() ?? ''])),
  );
  const [notice, setNotice] = useState('');
  const { run, loading, error } = useRebalancingRequest();

  async function submit(event: FormEvent) {
    event.preventDefault();
    setNotice('');
    const values = Object.fromEntries(
      Object.entries(inputs)
        .filter(([, value]) => value !== '')
        .map(([symbol, value]) => [symbol, Number(value)]),
    );
    const result = await run((signal) => saveRanges(actualId, plan.id, values, signal));
    if (result) setNotice('허용 범위를 저장했습니다.');
  }

  return (
    <form className="auth-form" onSubmit={(event) => void submit(event)}>
      {plan.items.map(({ symbol, targetWeightPercent }) => (
        <label key={symbol}>
          {symbol} 허용 차이 (%p) · 목표 {weightLabel(targetWeightPercent ?? null)}
          <input
            type="number"
            min={0}
            max={100}
            step="0.01"
            disabled={loading}
            value={inputs[symbol]}
            onChange={(event) => {
              setNotice('');
              setInputs({ ...inputs, [symbol]: event.target.value });
            }}
          />
        </label>
      ))}
      <button type="submit" disabled={loading}>
        {loading ? '저장하는 중…' : '허용 범위 저장'}
      </button>
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </form>
  );
}
