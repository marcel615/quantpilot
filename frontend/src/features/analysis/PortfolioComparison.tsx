import { useEffect, useRef, useState, type KeyboardEvent } from 'react';
import type { FieldError } from '../../shared/apiError';
import { requestComparison, type ComparisonOutcome } from './comparisonApi';
import {
  MAX_CANDIDATES,
  MAX_NAME_LENGTH,
  MAX_SCENARIOS,
  SCENARIO_TYPES,
  inputErrors,
  maxRows,
  newDraft,
  normalizeSymbol,
  rowsFor,
  scenarioLabel,
  type ComparisonReport,
  type Difference,
  type Draft,
  type Metrics,
  type Position,
  type Row,
  type ScenarioResult,
  type ScenarioType,
} from './comparisonModel';
import type { Confirmed } from './conditionsModel';

type State = { status: 'idle' } | { status: 'loading' } | ComparisonOutcome;

const percent = new Intl.NumberFormat('ko-KR', {
  style: 'percent',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
const points = new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
  signDisplay: 'exceptZero',
});
const weight = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const count = new Intl.NumberFormat('ko-KR');

const gap = (value: number) => `${points.format(value)}%p`;

const holding = (position: Position) =>
  `${position.symbol ?? '현금'} ${weight.format(position.weightPercent)}%`;

// Shown under the confirmed conditions. The parent mounts it per confirmation, so a new
// confirmation always starts without the previous drafts and report.
export function PortfolioComparison({ confirmed }: { confirmed: Confirmed }) {
  const [drafts, setDrafts] = useState<Draft[]>([]);
  const [nextId, setNextId] = useState(1);
  const [state, setState] = useState<State>({ status: 'idle' });
  const [problems, setProblems] = useState<FieldError[]>([]);
  const pending = useRef<AbortController | undefined>(undefined);
  useEffect(() => () => pending.current?.abort(), []);

  const loading = state.status === 'loading';
  const edit = (next: Draft[]) => {
    setDrafts(next);
    setProblems([]);
    if (state.status !== 'idle') setState({ status: 'idle' });
  };
  const update = (id: number, change: Partial<Draft>) =>
    edit(drafts.map((draft) => (draft.id === id ? { ...draft, ...change } : draft)));

  function add() {
    edit([...drafts, newDraft(nextId, 'CASH', confirmed)]);
    setNextId(nextId + 1);
  }

  async function run() {
    if (pending.current || drafts.length === 0) return;
    const local = inputErrors(drafts);
    if (local.length > 0) {
      setProblems(local);
      setState({ status: 'idle' });
      return;
    }
    const controller = new AbortController();
    pending.current = controller;
    setProblems([]);
    setState({ status: 'loading' });
    let outcome: ComparisonOutcome;
    try {
      outcome = await requestComparison(confirmed, drafts, controller.signal);
    } catch {
      outcome = { status: 'failed' };
    }
    if (pending.current === controller) pending.current = undefined;
    if (!controller.signal.aborted) {
      setState(outcome);
      setProblems(outcome.status === 'invalid' ? outcome.errors : []);
    }
  }

  // The inputs sit inside the conditions form: Enter must not confirm the conditions again.
  const keepForm = (event: KeyboardEvent) => {
    if (event.key === 'Enter' && event.target instanceof HTMLInputElement) event.preventDefault();
  };

  const covered = new Set<FieldError>();
  const problemsOf = (index: number) => {
    const prefix = `scenarios[${index}]`;
    const found = problems.filter(
      (item) =>
        item.field === prefix ||
        item.field.startsWith(prefix + '.') ||
        item.field.startsWith(prefix + '['),
    );
    found.forEach((item) => covered.add(item));
    return found;
  };
  const perScenario = drafts.map((_, index) => problemsOf(index));
  const general = problems.filter((item) => !covered.has(item));

  return (
    <section className="risk-analysis comparison" aria-label="편입 성과 비교" onKeyDown={keepForm}>
      <h4>편입 성과 비교</h4>
      <p className="market-note">
        확정된 조합과 비교 조합을 같은 거래일, 같은 분할조정 종가(배당 제외)로 계산합니다. 매 거래일
        목표 비중을 유지한다고 가정하며 현금 수익률과 거래 비용은 0입니다. 추천이 아니라 과거
        데이터의 비교입니다.
      </p>
      <fieldset disabled={loading} className="comparison-inputs">
        <legend className="visually-hidden">비교 조합 입력</legend>
        {drafts.map((draft, index) => (
          <ScenarioEditor
            key={draft.id}
            draft={draft}
            index={index}
            confirmed={confirmed}
            errors={perScenario[index]}
            onChange={(change) => update(draft.id, change)}
            onRemove={() => edit(drafts.filter((item) => item.id !== draft.id))}
          />
        ))}
        {general.map((item) => (
          <p role="alert" className="field-error" key={item.field + item.message}>
            {item.message}
          </p>
        ))}
        <div className="actions">
          <button
            type="button"
            className="secondary"
            disabled={drafts.length >= MAX_SCENARIOS}
            onClick={add}
          >
            비교 조합 추가
          </button>
          <span className="market-note">
            {drafts.length}/{MAX_SCENARIOS}개
          </span>
        </div>
      </fieldset>
      <div className="actions">
        <button type="button" disabled={loading || drafts.length === 0} onClick={() => void run()}>
          {loading ? '비교 중…' : state.status === 'loaded' ? '다시 비교' : '성과 비교 실행'}
        </button>
      </div>
      <div aria-live="polite">
        {loading && <p>시세를 불러와 조합을 비교하고 있습니다…</p>}
        {state.status === 'invalid' && <p role="alert">입력을 확인한 뒤 다시 실행하세요.</p>}
        {state.status === 'insufficient' && <Insufficient errors={state.errors} />}
        {state.status === 'failed' && (
          <p role="alert">
            {state.message ??
              '성과 비교를 하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.'}
          </p>
        )}
        {state.status === 'loaded' && <ComparisonResults report={state.report} />}
      </div>
    </section>
  );
}

function ScenarioEditor({
  draft,
  index,
  confirmed,
  errors,
  onChange,
  onRemove,
}: {
  draft: Draft;
  index: number;
  confirmed: Confirmed;
  errors: FieldError[];
  onChange: (change: Partial<Draft>) => void;
  onRemove: () => void;
}) {
  const label = `${index + 1}번 조합`;
  const setRow = (position: number, change: Partial<Row>) =>
    onChange({
      rows: draft.rows.map((row, at) => (at === position ? { ...row, ...change } : row)),
    });
  const changeType = (type: ScenarioType) =>
    onChange({ type, cash: '', rows: rowsFor(type, confirmed) });
  const editable = draft.type === 'CANDIDATE' || draft.type === 'CUSTOM';
  const invalid = errors.length > 0 || undefined;
  const describedBy = invalid && `scenario-${draft.id}-errors`;
  return (
    <div className="scenario" role="group" aria-label={label}>
      <div className="scenario-head">
        <label>
          {label} 이름
          <input
            type="text"
            value={draft.name}
            maxLength={MAX_NAME_LENGTH}
            aria-invalid={invalid}
            aria-describedby={describedBy}
            onChange={(event) => onChange({ name: event.target.value })}
          />
        </label>
        <label>
          {label} 유형
          <select
            value={draft.type}
            onChange={(event) => changeType(event.target.value as ScenarioType)}
          >
            {SCENARIO_TYPES.map((item) => (
              <option key={item.value} value={item.value}>
                {item.label}
              </option>
            ))}
          </select>
        </label>
        <button type="button" className="secondary" onClick={onRemove}>
          {label} 제거
        </button>
      </div>
      {draft.type === 'CASH' && (
        <label>
          {label} 현금 비중(%)
          <input
            type="text"
            inputMode="decimal"
            value={draft.cash}
            aria-invalid={invalid}
            aria-describedby={describedBy}
            onChange={(event) => onChange({ cash: event.target.value })}
          />
        </label>
      )}
      {draft.type === 'CASH' && (
        <p className="market-note">기존 조합의 비중을 같은 비율로 줄여 현금을 만듭니다.</p>
      )}
      {draft.type === 'CANDIDATE' && (
        <p className="market-note">
          기존 조합에 없는 종목을 최대 {MAX_CANDIDATES}개 편입하고, 기존 조합은 같은 비율로
          줄입니다.
        </p>
      )}
      {draft.type === 'WEIGHT_ADJUSTMENT' && (
        <p className="market-note">기존 종목의 새 비중을 입력합니다. 합계는 100%여야 합니다.</p>
      )}
      {draft.type === 'CUSTOM' && (
        <p className="market-note">종목과 비중을 직접 입력합니다. 합계는 100%여야 합니다.</p>
      )}
      {draft.type !== 'CASH' && (
        <div className="scenario-rows">
          {draft.rows.map((row, position) => (
            <div className="scenario-row" key={position}>
              {editable ? (
                <label>
                  {label} 종목 {position + 1}
                  <input
                    type="text"
                    value={row.symbol}
                    aria-invalid={invalid}
                    aria-describedby={describedBy}
                    autoCapitalize="characters"
                    onChange={(event) =>
                      setRow(position, { symbol: normalizeSymbol(event.target.value) })
                    }
                  />
                </label>
              ) : (
                <span className="scenario-symbol">{row.symbol}</span>
              )}
              <label>
                {label} {editable ? `종목 ${position + 1}` : row.symbol} 비중(%)
                <input
                  type="text"
                  inputMode="decimal"
                  value={row.weight}
                  aria-invalid={invalid}
                  aria-describedby={describedBy}
                  onChange={(event) => setRow(position, { weight: event.target.value })}
                />
              </label>
              {editable && (
                <button
                  type="button"
                  className="secondary"
                  disabled={draft.rows.length <= 1}
                  onClick={() => onChange({ rows: draft.rows.filter((_, at) => at !== position) })}
                >
                  {label} 종목 {position + 1} 제거
                </button>
              )}
            </div>
          ))}
          {editable && (
            <button
              type="button"
              className="secondary"
              disabled={draft.rows.length >= maxRows(draft.type)}
              onClick={() => onChange({ rows: [...draft.rows, { symbol: '', weight: '' }] })}
            >
              {label} 종목 추가
            </button>
          )}
        </div>
      )}
      {invalid && (
        <div id={describedBy || undefined}>
          {errors.map((item) => (
            <p role="alert" className="field-error" key={item.field + item.message}>
              {item.message}
            </p>
          ))}
        </div>
      )}
    </div>
  );
}

function Insufficient({ errors }: { errors: FieldError[] }) {
  return (
    <div role="alert" className="risk-insufficient">
      <p>
        비교에 필요한 가격 데이터가 부족해 결과를 계산하지 않았습니다. 분석 기간이나 종목을 바꿔
        보세요.
      </p>
      <ul>
        {errors.map((error) => (
          <li key={error.field + error.message}>{error.message}</li>
        ))}
      </ul>
    </div>
  );
}

function drawdownText(metrics: Metrics) {
  const { value, peakDate, troughDate } = metrics.maxDrawdown;
  return peakDate && troughDate
    ? `${percent.format(value)} (${peakDate} → ${troughDate})`
    : percent.format(value);
}

export function ComparisonResults({ report }: { report: ComparisonReport }) {
  const { dataPeriod, base, scenarios } = report;
  return (
    <div className="risk-report">
      <p className="market-note">
        {dataPeriod.startDate} ~ {dataPeriod.endDate}, 거래일 {count.format(dataPeriod.tradingDays)}
        일(일간 수익률 {count.format(dataPeriod.returnDays)}개) 기준이며 모든 조합이 같은 거래일을
        씁니다. 과거 데이터를 이용한 계산이며 미래 성과를 보장하지 않습니다. 차이는 (비교 조합 −
        기존 조합)이며, 최대 낙폭 차이가 +이면 낙폭이 더 깊다는 뜻입니다.
      </p>
      <div className="table-scroll" tabIndex={0}>
        <table aria-label="조합별 성과 비교">
          <thead>
            <tr>
              <th scope="col">
                <span className="visually-hidden">항목</span>
              </th>
              <th scope="col">기존 조합</th>
              {scenarios.map((item) => (
                <th scope="col" key={item.name}>
                  {item.name}
                  <span className="market-note"> {scenarioLabel(item.type)}</span>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            <tr>
              <th scope="row">구성</th>
              <td className="composition">{base.positions.map(holding).join(', ')}</td>
              {scenarios.map((item) => (
                <td className="composition" key={item.name}>
                  {item.positions.map(holding).join(', ')}
                </td>
              ))}
            </tr>
            <tr>
              <th scope="row">누적 수익률</th>
              <td>{percent.format(base.metrics.cumulativeReturn)}</td>
              {scenarios.map((item) => (
                <td key={item.name}>{percent.format(item.metrics.cumulativeReturn)}</td>
              ))}
            </tr>
            <tr>
              <th scope="row">연환산 변동성</th>
              <td>{percent.format(base.metrics.annualizedVolatility)}</td>
              {scenarios.map((item) => (
                <td key={item.name}>{percent.format(item.metrics.annualizedVolatility)}</td>
              ))}
            </tr>
            <tr>
              <th scope="row">최대 낙폭</th>
              <td>{drawdownText(base.metrics)}</td>
              {scenarios.map((item) => (
                <td key={item.name}>{drawdownText(item.metrics)}</td>
              ))}
            </tr>
            <DifferenceRows differences={scenarios.map((item) => item.versusBase)} />
          </tbody>
        </table>
      </div>
      {scenarios
        .filter((item) => item.matchedCash !== null)
        .map((item) => (
          <Decomposition key={item.name} scenario={item} />
        ))}
    </div>
  );
}

function DifferenceRows({ differences }: { differences: Difference[] }) {
  const rows: Array<[string, (value: Difference) => number]> = [
    ['누적 수익률 차이', (value) => value.cumulativeReturnPoints],
    ['연환산 변동성 차이', (value) => value.annualizedVolatilityPoints],
    ['최대 낙폭 차이', (value) => value.maxDrawdownPoints],
  ];
  return rows.map(([title, pick]) => (
    <tr key={title}>
      <th scope="row">기존 조합 대비 {title}</th>
      <td>—</td>
      {differences.map((value, index) => (
        <td key={index}>{gap(pick(value))}</td>
      ))}
    </tr>
  ));
}

function Decomposition({ scenario }: { scenario: ScenarioResult }) {
  const { matchedCash, versusMatchedCash, versusBase } = scenario;
  if (matchedCash === null || versusMatchedCash === null) return null;
  const rows: Array<[string, (value: Difference) => number]> = [
    ['누적 수익률', (value) => value.cumulativeReturnPoints],
    ['연환산 변동성', (value) => value.annualizedVolatilityPoints],
    ['최대 낙폭', (value) => value.maxDrawdownPoints],
  ];
  return (
    <>
      <h5>{scenario.name} 효과 분해</h5>
      <p className="market-note">
        같은 비중({weight.format(matchedCash.cashPercent)}%)을 현금으로 둔 조합과 비교해, 기존 조합
        대비 차이를 위험 자산 비중이 줄어든 효과와 신규 자산을 더한 효과로 나눕니다.
      </p>
      <div className="table-scroll" tabIndex={0}>
        <table aria-label={`${scenario.name} 효과 분해`}>
          <thead>
            <tr>
              <th scope="col">
                <span className="visually-hidden">항목</span>
              </th>
              <th scope="col">위험 자산 비중 감소 효과</th>
              <th scope="col">신규 자산 추가 효과</th>
              <th scope="col">합계(기존 조합 대비)</th>
            </tr>
          </thead>
          <tbody>
            {rows.map(([title, pick]) => (
              <tr key={title}>
                <th scope="row">{title}</th>
                <td>{gap(pick(matchedCash.versusBase))}</td>
                <td>{gap(pick(versusMatchedCash))}</td>
                <td>{gap(pick(versusBase))}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
