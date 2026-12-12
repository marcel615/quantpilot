import { useState } from 'react';
import type { InstrumentSymbol } from '../../shared/symbols';

import {
  RISK_TARGETS,
  defaultPeriod,
  equalWeights,
  notNumeric,
  toNumber,
  type ConditionsRequest,
  type Confirmed,
  type RiskTarget,
  type WeightMode,
} from './conditionsModel';
import { PortfolioComparison } from './PortfolioComparison';
import { RiskAnalysis } from './RiskAnalysis';
import { Recommendations } from './Recommendations';
import { useConditionSubmission } from './useConditionSubmission';

const percent = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const riskLabel = (value: RiskTarget) =>
  RISK_TARGETS.find((target) => target.value === value)?.label ?? value;

export function AnalysisConditions({
  selectedSymbols,
  comparing = false,
}: {
  comparing?: boolean;
  selectedSymbols: readonly InstrumentSymbol[];
}) {
  const [period, setPeriod] = useState(defaultPeriod);
  const [riskTarget, setRiskTarget] = useState<RiskTarget>('MAX_DRAWDOWN');
  const [mode, setMode] = useState<WeightMode>('AUTO');
  const [minimum, setMinimum] = useState('');
  const [manual, setManual] = useState<Record<string, string>>({});

  const request: ConditionsRequest = {
    symbols: selectedSymbols,
    period,
    riskTarget,
    weights:
      mode === 'AUTO'
        ? { mode, minimumWeightPercent: minimum.trim() === '' ? 0 : toNumber(minimum) }
        : {
            mode,
            allocations: selectedSymbols.map((symbol) => ({
              symbol,
              weightPercent: toNumber(manual[symbol]),
            })),
          },
  };
  const { result: current, submit } = useConditionSubmission(JSON.stringify(request));
  const errors = current?.status === 'rejected' ? current.errors : [];
  const errorsAt = (prefix: string) =>
    errors.filter(
      (error) =>
        error.field === prefix ||
        error.field.startsWith(prefix + '.') ||
        error.field.startsWith(prefix + '['),
    );
  const messages = (prefix: string) =>
    errorsAt(prefix).map((error) => (
      <p role="alert" className="field-error" key={error.field + error.message}>
        {error.message}
      </p>
    ));

  function submitForm() {
    const unreadable =
      mode === 'AUTO'
        ? notNumeric(minimum, 'weights.minimumWeightPercent')
        : selectedSymbols.flatMap((symbol, index) =>
            notNumeric(manual[symbol], `weights.allocations[${index}].weightPercent`),
          );
    void submit(unreadable);
  }

  const submitting = current?.status === 'submitting';
  function fillEqual() {
    const weights = equalWeights(selectedSymbols.length);
    setManual(Object.fromEntries(selectedSymbols.map((symbol, index) => [symbol, weights[index]])));
  }
  const invalid = (prefix: string) => errorsAt(prefix).length > 0 || undefined;
  const hasError = (...fields: string[]) =>
    errors.some((error) => fields.includes(error.field)) || undefined;
  // Errors for a field that no control above shows still reach the user.
  const shownPrefixes = [
    'symbols',
    'period',
    'riskTarget',
    'weights.mode',
    'body',
    mode === 'AUTO' ? 'weights.minimumWeightPercent' : 'weights.allocations',
  ];
  const otherErrors = errors.filter(
    (error) =>
      !shownPrefixes.some(
        (prefix) =>
          error.field === prefix ||
          error.field.startsWith(prefix + '.') ||
          error.field.startsWith(prefix + '['),
      ),
  );

  return (
    <form
      className="conditions"
      noValidate
      onSubmit={(event) => {
        event.preventDefault();
        submitForm();
      }}
    >
      <h3>분석 조건</h3>
      {messages('symbols')}
      <fieldset>
        <legend>분석 기간 (UTC 기준, 최소 90일)</legend>
        <label>
          시작일
          <input
            type="date"
            value={period.startDate}
            aria-invalid={hasError('period.startDate', 'period')}
            onChange={(event) => setPeriod({ ...period, startDate: event.target.value })}
          />
        </label>
        <label>
          종료일
          <input
            type="date"
            value={period.endDate}
            aria-invalid={hasError('period.endDate', 'period')}
            onChange={(event) => setPeriod({ ...period, endDate: event.target.value })}
          />
        </label>
        {messages('period')}
      </fieldset>
      <fieldset>
        <legend>줄이고 싶은 위험</legend>
        {RISK_TARGETS.map((target) => (
          <label key={target.value}>
            <input
              type="radio"
              name="riskTarget"
              value={target.value}
              checked={riskTarget === target.value}
              onChange={() => setRiskTarget(target.value)}
            />{' '}
            {target.label}
          </label>
        ))}
        {messages('riskTarget')}
      </fieldset>
      <fieldset>
        <legend>비중</legend>
        <label>
          <input
            type="radio"
            name="weightMode"
            value="AUTO"
            checked={mode === 'AUTO'}
            onChange={() => setMode('AUTO')}
          />{' '}
          자동 (동일 비중에서 시작)
        </label>
        <label>
          <input
            type="radio"
            name="weightMode"
            value="MANUAL"
            checked={mode === 'MANUAL'}
            onChange={() => setMode('MANUAL')}
          />{' '}
          직접 입력
        </label>
        {messages('weights.mode')}
        {mode === 'AUTO' ? (
          <>
            <label>
              종목별 최소 비중 (%, 선택)
              <input
                type="text"
                inputMode="decimal"
                value={minimum}
                aria-invalid={invalid('weights.minimumWeightPercent')}
                onChange={(event) => setMinimum(event.target.value)}
              />
            </label>
            {messages('weights.minimumWeightPercent')}
          </>
        ) : (
          <>
            {selectedSymbols.length === 0 ? (
              <p>분석 대상을 선택하면 종목별 비중을 입력할 수 있습니다.</p>
            ) : (
              <div className="weight-inputs">
                {selectedSymbols.map((symbol, index) => (
                  <label key={symbol}>
                    {symbol} 비중 (%)
                    <input
                      type="text"
                      inputMode="decimal"
                      value={manual[symbol] ?? ''}
                      aria-invalid={invalid(`weights.allocations[${index}]`)}
                      onChange={(event) => setManual({ ...manual, [symbol]: event.target.value })}
                    />
                  </label>
                ))}
                <button type="button" className="secondary" onClick={fillEqual}>
                  동일 비중으로 채우기
                </button>
              </div>
            )}
            {messages('weights.allocations')}
          </>
        )}
      </fieldset>
      {messages('body')}
      {otherErrors.map((error) => (
        <p role="alert" className="field-error" key={error.field + error.message}>
          {error.message}
        </p>
      ))}
      <div className="actions">
        <button type="submit" disabled={submitting}>
          {submitting ? '확인 중…' : '분석 조건 확인'}
        </button>
      </div>
      {current?.status === 'failed' && (
        <p role="alert">
          {current.message ??
            '분석 조건을 확인하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.'}
        </p>
      )}
      <div aria-live="polite">
        {current?.status === 'confirmed' && <Confirmation confirmed={current.confirmed} />}
      </div>
      {comparing &&
        (current?.status === 'confirmed' ? (
          <Recommendations confirmed={current.confirmed} />
        ) : (
          <p>
            분석 조건을 확인하면 수익 추구형, 균형형, 안정 추구형의 추천 조합을 비교할 수 있습니다.
          </p>
        ))}
      {!comparing && current?.status === 'confirmed' && (
        <RiskAnalysis confirmed={current.confirmed} />
      )}
      {!comparing && current?.status === 'confirmed' && (
        <PortfolioComparison confirmed={current.confirmed} />
      )}
    </form>
  );
}

function Confirmation({ confirmed }: { confirmed: Confirmed }) {
  return (
    <section className="confirmation" aria-label="확정된 분석 조건">
      <h4>확정된 분석 조건</h4>
      <dl>
        <div>
          <dt>분석 기간</dt>
          <dd>
            {confirmed.period.startDate} ~ {confirmed.period.endDate}
          </dd>
        </div>
        <div>
          <dt>줄이고 싶은 위험</dt>
          <dd>{riskLabel(confirmed.riskTarget)}</dd>
        </div>
        <div>
          <dt>
            {confirmed.weights.mode === 'AUTO' ? '자동 비중 (동일 비중 시작)' : '직접 입력 비중'}
          </dt>
          <dd>
            <ul className="analysis-symbols">
              {confirmed.weights.allocations.map((item) => (
                <li key={item.symbol}>
                  <span>{item.symbol}</span>
                  <span>{percent.format(item.weightPercent)}%</span>
                </li>
              ))}
            </ul>
            {confirmed.weights.mode === 'AUTO' &&
              confirmed.weights.minimumWeightPercent !== undefined && (
                <span className="market-note">
                  종목별 최소 비중 {percent.format(confirmed.weights.minimumWeightPercent)}%
                </span>
              )}
          </dd>
        </div>
      </dl>
    </section>
  );
}
