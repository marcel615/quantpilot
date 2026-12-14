import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { ComparisonResults } from '../analysis/PortfolioComparison';
import { defaultPeriod } from '../analysis/conditionsModel';
import { useAuth } from '../auth/index';
import { LineInputs } from './LineInputs';
import {
  MAX_CANDIDATES,
  checkCandidates,
  emptyLine,
  hasErrors,
  noErrors,
  placeServerErrors,
  type FormErrors,
} from './portfolioModel';
import { compareInclusion, type InclusionComparison as Result } from './portfolioApi';
import { money } from './ValuationView';

const GENERAL_FAILURE = '비교하지 못했습니다. 잠시 후 다시 시도해 주세요.';

type State = { status: 'idle' } | { status: 'loading' } | { status: 'ready'; result: Result };

// Compares the whole account (every actual portfolio, consolidated by symbol) before and after adding candidates.
export function InclusionComparison() {
  const { signedOut } = useAuth();
  const [period, setPeriod] = useState(defaultPeriod);
  const [lines, setLines] = useState([emptyLine(0)]);
  const [errors, setErrors] = useState<FormErrors>(noErrors(1));
  const [notice, setNotice] = useState('');
  const [state, setState] = useState<State>({ status: 'idle' });
  const nextKey = useRef(1);
  const pending = useRef<AbortController | null>(null);
  const newKey = useCallback(() => nextKey.current++, []);

  useEffect(() => () => pending.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setNotice('');
    const checked = checkCandidates(lines);
    if (!period.startDate || !period.endDate)
      checked.errors.rest.push('분석 기간의 시작일과 종료일을 입력해 주세요.');
    else if (period.startDate >= period.endDate) {
      checked.errors.rest.push('시작일은 종료일보다 앞이어야 합니다.');
    }
    setErrors(checked.errors);
    if (checked.candidates === null || checked.errors.rest.length > 0) return;

    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setState({ status: 'loading' });
    try {
      const outcome = await compareInclusion(
        { period, candidates: checked.candidates },
        controller.signal,
      );
      if (outcome.status === 'ok') {
        setState({ status: 'ready', result: outcome.data });
        return;
      }
      setState({ status: 'idle' });
      if (outcome.status === 'signedOut') signedOut();
      else if (outcome.status === 'rejected') {
        const placed = placeServerErrors(outcome.errors, lines.length, 'candidates');
        setErrors(placed);
        setNotice(hasErrors(placed) ? '' : outcome.message);
      } else setNotice(GENERAL_FAILURE);
    } catch {
      if (!controller.signal.aborted) {
        setState({ status: 'idle' });
        setNotice(GENERAL_FAILURE);
      }
    }
  }

  const loading = state.status === 'loading';
  return (
    <section className="panel comparison-section" aria-labelledby="inclusion-title">
      <h2 id="inclusion-title">계좌 전체 편입 전후 비교</h2>
      <p>
        모든 실제 투자를 종목별로 합친 현재 평가 비중을 기존 조합으로 삼고, 후보 종목을 더했을 때
        수익률·변동성·최대 낙폭이 어떻게 달라지는지 과거 데이터로 비교합니다. 투자 계획은 포함하지
        않습니다.
      </p>
      <form className="auth-form" onSubmit={(event) => void submit(event)} noValidate>
        <div className="scenario-row">
          <label>
            분석 시작일
            <input
              type="date"
              value={period.startDate}
              onChange={(event) => setPeriod({ ...period, startDate: event.target.value })}
            />
          </label>
          <label>
            분석 종료일
            <input
              type="date"
              value={period.endDate}
              onChange={(event) => setPeriod({ ...period, endDate: event.target.value })}
            />
          </label>
        </div>
        <LineInputs
          kind="PLAN"
          lines={lines}
          errors={errors}
          idPrefix="candidate"
          weightLabel="편입 비중(%)"
          maxLines={MAX_CANDIDATES}
          onChange={(next) => {
            setLines(next);
            setErrors(noErrors(next.length));
          }}
          newKey={newKey}
        />
        {errors.list && (
          <p role="alert" className="field-error">
            {errors.list}
          </p>
        )}
        {errors.rest.map((message) => (
          <p role="alert" className="field-error" key={message}>
            {message}
          </p>
        ))}
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <button type="submit" disabled={loading}>
          {loading ? '비교하는 중…' : '편입 전후 비교'}
        </button>
      </form>
      {loading && <p role="status">가격 데이터를 불러와 비교하는 중입니다.</p>}
      {state.status === 'ready' && (
        <div className="risk-analysis comparison">
          <p className="market-note">
            {state.result.holdings.asOf} 종가 기준 평가금액{' '}
            {money(state.result.holdings.marketValue)}의 비중(
            {state.result.holdings.allocations
              .map((item) => `${item.symbol} ${item.weightPercent}%`)
              .join(', ')}
            )을 기존 조합으로 사용했습니다. 이 비중을 기간 내내 유지했다고 가정한 과거 계산입니다.
          </p>
          <ComparisonResults report={state.result.comparison} />
        </div>
      )}
    </section>
  );
}
