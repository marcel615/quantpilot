import { useState } from 'react';
import type { InstrumentSymbol } from '../market';

const RISK_TARGETS = [
  { value: 'MAX_DRAWDOWN', label: '최대 낙폭' },
  { value: 'CRASH_DAY_LOSS', label: '급락일 손실' },
  { value: 'VOLATILITY', label: '변동성' },
] as const;

type RiskTarget = (typeof RISK_TARGETS)[number]['value'];
type WeightMode = 'AUTO' | 'MANUAL';
type FieldError = { field: string; message: string };
type Allocation = { symbol: string; weightPercent: number };
type Confirmed = {
  symbols: string[];
  period: { startDate: string; endDate: string };
  riskTarget: RiskTarget;
  weights: { mode: WeightMode; minimumWeightPercent?: number; allocations: Allocation[] };
};
type Outcome =
  | { status: 'submitting' }
  | { status: 'confirmed'; confirmed: Confirmed }
  | { status: 'rejected'; errors: FieldError[] }
  | { status: 'failed' };

const percent = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const riskLabel = (value: RiskTarget) => RISK_TARGETS.find((target) => target.value === value)?.label ?? value;

function isoDate(date: Date) {
  return date.toISOString().slice(0, 10);
}

function defaultPeriod() {
  const end = new Date();
  const start = new Date(Date.UTC(end.getUTCFullYear() - 3, end.getUTCMonth(), end.getUTCDate()));
  return { startDate: isoDate(start), endDate: isoDate(end) };
}

function equalWeights(count: number) {
  const cents = 10000;
  const base = Math.floor(cents / count);
  const extra = cents % count;
  return Array.from({ length: count }, (_, index) => ((base + (index < extra ? 1 : 0)) / 100).toFixed(2));
}

const DECIMAL_TEXT = /^-?\d{1,9}(\.\d{1,9})?$/;

function toNumber(text: string | undefined) {
  const value = (text ?? '').trim();
  return DECIMAL_TEXT.test(value) ? Number(value) : null;
}

export function AnalysisConditions({ selectedSymbols }: { selectedSymbols: readonly InstrumentSymbol[] }) {
  const [period, setPeriod] = useState(defaultPeriod);
  const [riskTarget, setRiskTarget] = useState<RiskTarget>('MAX_DRAWDOWN');
  const [mode, setMode] = useState<WeightMode>('AUTO');
  const [minimum, setMinimum] = useState('');
  const [manual, setManual] = useState<Record<string, string>>({});
  const [outcome, setOutcome] = useState<{ key: string; result: Outcome }>();

  const request = {
    symbols: selectedSymbols,
    period,
    riskTarget,
    weights: mode === 'AUTO'
      ? { mode, minimumWeightPercent: minimum.trim() === '' ? 0 : toNumber(minimum) }
      : {
        mode,
        allocations: selectedSymbols.map((symbol) => ({ symbol, weightPercent: toNumber(manual[symbol]) })),
      },
  };
  const requestKey = JSON.stringify(request);
  const current = outcome?.key === requestKey ? outcome.result : undefined;
  const errors = current?.status === 'rejected' ? current.errors : [];
  const errorsAt = (prefix: string) => errors.filter((error) => error.field === prefix
    || error.field.startsWith(prefix + '.') || error.field.startsWith(prefix + '['));
  const messages = (prefix: string) => errorsAt(prefix).map((error) => (
    <p role="alert" className="field-error" key={error.field + error.message}>{error.message}</p>
  ));

  function notNumeric(text: string | undefined, field: string): FieldError[] {
    return (text ?? '').trim() !== '' && toNumber(text) === null
      ? [{ field, message: '비중은 숫자로 입력하세요.' }] : [];
  }

  async function submit() {
    const key = requestKey;
    const unreadable = mode === 'AUTO'
      ? notNumeric(minimum, 'weights.minimumWeightPercent')
      : selectedSymbols.flatMap((symbol, index) => notNumeric(manual[symbol], `weights.allocations[${index}].weightPercent`));
    if (unreadable.length > 0) {
      setOutcome({ key, result: { status: 'rejected', errors: unreadable } });
      return;
    }
    setOutcome({ key, result: { status: 'submitting' } });
    try {
      const response = await fetch('/api/analysis/conditions', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: key,
      });
      let result: Outcome = { status: 'failed' };
      if (response.ok) {
        result = { status: 'confirmed', confirmed: await response.json() as Confirmed };
      } else if (response.status === 400) {
        const body = await response.json() as { errors?: FieldError[] };
        if (Array.isArray(body.errors) && body.errors.length > 0) result = { status: 'rejected', errors: body.errors };
      }
      setOutcome((previous) => (previous?.key === key ? { key, result } : previous));
    } catch {
      setOutcome((previous) => (previous?.key === key ? { key, result: { status: 'failed' } } : previous));
    }
  }

  const submitting = current?.status === 'submitting';
  const fillEqual = () => setManual(Object.fromEntries(
    selectedSymbols.map((symbol, index) => [symbol, equalWeights(selectedSymbols.length)[index]])));
  const invalid = (prefix: string) => errorsAt(prefix).length > 0 || undefined;
  const hasError = (...fields: string[]) => errors.some((error) => fields.includes(error.field)) || undefined;
  // Errors for a field that no control above shows still reach the user.
  const shownPrefixes = ['symbols', 'period', 'riskTarget', 'weights.mode', 'body',
    mode === 'AUTO' ? 'weights.minimumWeightPercent' : 'weights.allocations'];
  const otherErrors = errors.filter((error) => !shownPrefixes.some((prefix) => error.field === prefix
    || error.field.startsWith(prefix + '.') || error.field.startsWith(prefix + '[')));

  return (
    <form className="conditions" noValidate onSubmit={(event) => {
      event.preventDefault();
      void submit();
    }}>
      <h3>분석 조건</h3>
      {messages('symbols')}
      <fieldset>
        <legend>분석 기간 (UTC 기준, 최소 90일)</legend>
        <label>시작일
          <input type="date" value={period.startDate} aria-invalid={hasError('period.startDate', 'period')}
            onChange={(event) => setPeriod({ ...period, startDate: event.target.value })} />
        </label>
        <label>종료일
          <input type="date" value={period.endDate} aria-invalid={hasError('period.endDate', 'period')}
            onChange={(event) => setPeriod({ ...period, endDate: event.target.value })} />
        </label>
        {messages('period')}
      </fieldset>
      <fieldset>
        <legend>줄이고 싶은 위험</legend>
        {RISK_TARGETS.map((target) => (
          <label key={target.value}>
            <input type="radio" name="riskTarget" value={target.value} checked={riskTarget === target.value}
              onChange={() => setRiskTarget(target.value)} /> {target.label}
          </label>
        ))}
        {messages('riskTarget')}
      </fieldset>
      <fieldset>
        <legend>비중</legend>
        <label>
          <input type="radio" name="weightMode" value="AUTO" checked={mode === 'AUTO'}
            onChange={() => setMode('AUTO')} /> 자동 (동일 비중에서 시작)
        </label>
        <label>
          <input type="radio" name="weightMode" value="MANUAL" checked={mode === 'MANUAL'}
            onChange={() => setMode('MANUAL')} /> 직접 입력
        </label>
        {messages('weights.mode')}
        {mode === 'AUTO' ? (
          <>
            <label>종목별 최소 비중 (%, 선택)
              <input type="text" inputMode="decimal" value={minimum} aria-invalid={invalid('weights.minimumWeightPercent')}
                onChange={(event) => setMinimum(event.target.value)} />
            </label>
            {messages('weights.minimumWeightPercent')}
          </>
        ) : (
          <>
            {selectedSymbols.length === 0 ? <p>분석 대상을 선택하면 종목별 비중을 입력할 수 있습니다.</p> : (
              <div className="weight-inputs">
                {selectedSymbols.map((symbol, index) => (
                  <label key={symbol}>{symbol} 비중 (%)
                    <input type="text" inputMode="decimal" value={manual[symbol] ?? ''}
                      aria-invalid={invalid(`weights.allocations[${index}]`)}
                      onChange={(event) => setManual({ ...manual, [symbol]: event.target.value })} />
                  </label>
                ))}
                <button type="button" className="secondary" onClick={fillEqual}>동일 비중으로 채우기</button>
              </div>
            )}
            {messages('weights.allocations')}
          </>
        )}
      </fieldset>
      {messages('body')}
      {otherErrors.map((error) => <p role="alert" className="field-error" key={error.field + error.message}>{error.message}</p>)}
      <div className="actions">
        <button type="submit" disabled={submitting}>{submitting ? '확인 중…' : '분석 조건 확인'}</button>
      </div>
      {current?.status === 'failed' && (
        <p role="alert">분석 조건을 확인하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.</p>
      )}
      <div aria-live="polite">
        {current?.status === 'confirmed' && <Confirmation confirmed={current.confirmed} />}
      </div>
    </form>
  );
}

function Confirmation({ confirmed }: { confirmed: Confirmed }) {
  return (
    <section className="confirmation" aria-label="확정된 분석 조건">
      <h4>확정된 분석 조건</h4>
      <dl>
        <div><dt>분석 기간</dt><dd>{confirmed.period.startDate} ~ {confirmed.period.endDate}</dd></div>
        <div><dt>줄이고 싶은 위험</dt><dd>{riskLabel(confirmed.riskTarget)}</dd></div>
        <div>
          <dt>{confirmed.weights.mode === 'AUTO' ? '자동 비중 (동일 비중 시작)' : '직접 입력 비중'}</dt>
          <dd>
            <ul className="analysis-symbols">
              {confirmed.weights.allocations.map((item) => (
                <li key={item.symbol}><span>{item.symbol}</span><span>{percent.format(item.weightPercent)}%</span></li>
              ))}
            </ul>
            {confirmed.weights.mode === 'AUTO' && confirmed.weights.minimumWeightPercent !== undefined && (
              <span className="market-note">종목별 최소 비중 {percent.format(confirmed.weights.minimumWeightPercent)}%</span>
            )}
          </dd>
        </div>
      </dl>
    </section>
  );
}
