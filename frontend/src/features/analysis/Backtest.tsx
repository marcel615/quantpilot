import { useEffect, useRef, useState, type FormEvent } from 'react';
import { Action, Card } from '../../shared/Panel';
import type { ApiError } from '../../shared/apiError';
import { cadences, runBacktest, type Cadence, type Report } from './backtestApi';
import { readBacktestRecommendations } from './backtestRecommendation';
import { BacktestResults } from './BacktestResults';

type AssetDraft = { id: number; symbol: string; weight: string };
type StrategyDraft = {
  id: number;
  name: string;
  allocations: AssetDraft[];
  initial: string;
  monthly: string;
  rebalance: Cadence;
};
type State =
  | { status: 'idle' | 'loading' }
  | { status: 'ready'; report: Report }
  | { status: 'error'; error?: ApiError };

function blank(id: number, assetId: number): StrategyDraft {
  return {
    id,
    name: '조합 ' + id,
    allocations: [{ id: assetId, symbol: '', weight: '100' }],
    initial: '10000',
    monthly: '0',
    rebalance: 'NONE',
  };
}

export default function Backtest() {
  const [imported] = useState(() => readBacktestRecommendations(window.location.hash));
  const [start, setStart] = useState('');
  const [end, setEnd] = useState('');
  const [strategies, setStrategies] = useState<StrategyDraft[]>(() =>
    imported
      ? imported.mixes.map((mix, index) => ({
          ...blank(index + 1, 0),
          name: mix.name,
          allocations: mix.allocations.map((row, asset) => ({
            id: asset + 1,
            symbol: row.symbol,
            weight: String(row.weightPercent),
          })),
        }))
      : [blank(1, 2)],
  );
  const ids = useRef(100);
  const pending = useRef<AbortController | null>(null);
  const [state, setState] = useState<State>({ status: 'idle' });
  useEffect(() => () => pending.current?.abort(), []);

  function change(strategy: StrategyDraft) {
    setStrategies((previous) =>
      previous.map((item) => (item.id === strategy.id ? strategy : item)),
    );
    setState({ status: 'idle' });
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending.current) return;
    if (imported && start <= imported.selectionEnd) {
      setState({
        status: 'error',
        error: {
          code: 'SELECTION_WINDOW',
          message: '추천 선정일 이후의 시작일을 입력하세요.',
          errors: [],
        },
      });
      return;
    }
    const controller = new AbortController();
    pending.current = controller;
    setState({ status: 'loading' });
    try {
      const next = await runBacktest(
        {
          period: { startDate: start, endDate: end },
          strategies: strategies.map((item) => ({
            name: item.name.trim(),
            allocations: item.allocations.map((row) => ({
              symbol: row.symbol.trim().toUpperCase(),
              weightPercent: Number(row.weight),
            })),
            initialInvestment: Number(item.initial),
            monthlyContribution: Number(item.monthly),
            rebalance: item.rebalance,
          })),
        },
        controller.signal,
      );
      if (!controller.signal.aborted) setState(next);
    } catch {
      if (!controller.signal.aborted) setState({ status: 'error' });
    } finally {
      pending.current = null;
    }
  }

  return (
    <Card title="포트폴리오 백테스트">
      <p>
        동일한 기간에 일시불·적립식, 리밸런싱 주기, 방어 자산 편입 등 서로 다른 조합을 비교하세요.
      </p>
      {imported && (
        <p>
          가져온 추천 조합의 선정 기간은 {imported.selectionEnd}에 끝났습니다. 그 이후의 거래일로
          검증하세요.
        </p>
      )}
      <form className="conditions backtest-form" onSubmit={(event) => void submit(event)}>
        <fieldset disabled={state.status === 'loading'}>
          <legend>공통 기간</legend>
          <div className="weight-inputs">
            <label>
              시작일
              <input
                type="date"
                required
                value={start}
                onChange={(event) => {
                  setStart(event.target.value);
                  setState({ status: 'idle' });
                }}
              />
            </label>
            <label>
              종료일
              <input
                type="date"
                required
                value={end}
                onChange={(event) => {
                  setEnd(event.target.value);
                  setState({ status: 'idle' });
                }}
              />
            </label>
          </div>
        </fieldset>
        {strategies.map((strategy, index) => (
          <fieldset key={strategy.id} disabled={state.status === 'loading'}>
            <legend>비교 조합 {index + 1}</legend>
            <div className="weight-inputs">
              <label>
                조합 이름
                <input
                  required
                  maxLength={60}
                  value={strategy.name}
                  onChange={(event) => change({ ...strategy, name: event.target.value })}
                />
              </label>
              <label>
                초기 투자금 (USD)
                <input
                  type="number"
                  required
                  min="0"
                  max="1000000000"
                  step="0.01"
                  value={strategy.initial}
                  onChange={(event) => change({ ...strategy, initial: event.target.value })}
                />
              </label>
              <label>
                매월 추가 투자금 (USD)
                <input
                  type="number"
                  required
                  min="0"
                  max="1000000000"
                  step="0.01"
                  value={strategy.monthly}
                  onChange={(event) => change({ ...strategy, monthly: event.target.value })}
                />
              </label>
              <label>
                리밸런싱 주기
                <select
                  value={strategy.rebalance}
                  onChange={(event) =>
                    change({ ...strategy, rebalance: event.target.value as Cadence })
                  }
                >
                  {Object.entries(cadences).map(([value, label]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            {strategy.allocations.map((row, rowIndex) => (
              <div className="weight-inputs" key={row.id}>
                <label>
                  티커 {rowIndex + 1}
                  <input
                    maxLength={17}
                    required
                    value={row.symbol}
                    onChange={(event) =>
                      change({
                        ...strategy,
                        allocations: strategy.allocations.map((asset) =>
                          asset.id === row.id ? { ...asset, symbol: event.target.value } : asset,
                        ),
                      })
                    }
                  />
                </label>
                <label>
                  비중 {rowIndex + 1} (%)
                  <input
                    type="number"
                    required
                    min="0.01"
                    max="100"
                    step="0.01"
                    value={row.weight}
                    onChange={(event) =>
                      change({
                        ...strategy,
                        allocations: strategy.allocations.map((asset) =>
                          asset.id === row.id ? { ...asset, weight: event.target.value } : asset,
                        ),
                      })
                    }
                  />
                </label>
                {strategy.allocations.length > 1 && (
                  <button
                    type="button"
                    className="secondary"
                    aria-label={`종목 ${rowIndex + 1} 삭제`}
                    onClick={() =>
                      change({
                        ...strategy,
                        allocations: strategy.allocations.filter((asset) => asset.id !== row.id),
                      })
                    }
                  >
                    종목 삭제
                  </button>
                )}
              </div>
            ))}
            <div className="actions">
              <button
                type="button"
                className="secondary"
                disabled={strategy.allocations.length >= 40}
                onClick={() =>
                  change({
                    ...strategy,
                    allocations: [
                      ...strategy.allocations,
                      { id: ++ids.current, symbol: '', weight: '' },
                    ],
                  })
                }
              >
                종목 추가
              </button>
              <button
                type="button"
                className="secondary"
                disabled={strategies.length >= 6}
                onClick={() => {
                  const id = ++ids.current;
                  setStrategies([
                    ...strategies,
                    { ...strategy, id, name: strategy.name + ' 복사' },
                  ]);
                  setState({ status: 'idle' });
                }}
              >
                조합 복사
              </button>
              {strategies.length > 1 && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() => {
                    setStrategies(strategies.filter((item) => item.id !== strategy.id));
                    setState({ status: 'idle' });
                  }}
                >
                  조합 삭제
                </button>
              )}
            </div>
          </fieldset>
        ))}
        <div className="actions">
          <button
            type="button"
            className="secondary"
            disabled={strategies.length >= 6 || state.status === 'loading'}
            onClick={() => {
              const strategy = blank(++ids.current, ++ids.current);
              setStrategies([
                ...strategies,
                { ...strategy, name: '조합 ' + (strategies.length + 1) },
              ]);
              setState({ status: 'idle' });
            }}
          >
            빈 조합 추가
          </button>
          <button type="submit" disabled={state.status === 'loading'}>
            백테스트 실행
          </button>
        </div>
      </form>
      {state.status === 'loading' && (
        <p role="status">과거 시세를 조회하고 조합별 성과를 계산하고 있습니다.</p>
      )}
      {state.status === 'error' && (
        <div role="alert">
          <p>
            {state.error?.message ?? '백테스트를 완료하지 못했습니다. 잠시 후 다시 시도하세요.'}
          </p>
          {state.error?.errors.length ? (
            <ul>
              {state.error.errors.map((item) => (
                <li key={item.field + item.message}>{item.message}</li>
              ))}
            </ul>
          ) : null}
        </div>
      )}
      {state.status === 'ready' && <BacktestResults report={state.report} />}
      <details open>
        <summary>데이터와 계산 가정</summary>
        <p>
          현재 지원 목록에 있는 미국 주식·ETF의 Alpaca IEX USD 분할조정 종가를 사용합니다. 상장폐지
          종목은 목록에서 빠져 있어 과거 시장 전체를 대표하기 어렵습니다.
          배당·환율·이자·세금·수수료·슬리피지는 제외합니다. 최소 21개의 완료 거래일에서 모든 종목의
          시세가 필요하며 결측을 채우지 않습니다.
        </p>
        <p>
          첫 거래일 종가에 초기 투자금과 첫 월 투자금을 집행하고, 이후 달의 첫 거래일 종가에 추가
          투자금을 집행합니다. 소수점 수량을 허용합니다. 리밸런싱 날에는 추가 투자금을 합쳐 목표
          비중으로 조정하고, 다른 날의 새 투자금만 목표 비중으로 나눕니다.
        </p>
        <p>
          수익률과 최대 낙폭은 입금 영향을 제외한 시간가중 성과 기준입니다. 같은 과거 기간에 맞춰
          고른 조합을 다시 평가하면 성과가 과대평가될 수 있습니다. 과거 성과는 미래 성과를 보장하지
          않습니다.
        </p>
      </details>
      <Action to="/analysis">포트폴리오 분석으로 돌아가기</Action>
    </Card>
  );
}
