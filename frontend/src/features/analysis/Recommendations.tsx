import { useEffect, useRef, useState } from 'react';
import type { Confirmed } from './conditionsModel';
import { planPath } from '../personal/portfolioModel';
import { ComparisonResults } from './PortfolioComparison';
import { recommendedBacktestHref } from './backtestRecommendation';
import {
  requestRecommendations,
  type Outcome,
  type RecommendationReport,
  type Recommendation,
} from './recommendationsApi';

const labels = {
  RETURN: ['수익 추구형', '누적 수익률이 가장 높습니다.'],
  BALANCED: ['균형형', '수익률과 낙폭 감소폭의 순위 합이 가장 작습니다.'],
  STABILITY: ['안정 추구형', '같은 비중의 현금 대비 낙폭 감소폭이 가장 큽니다.'],
};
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
type State = { status: 'idle' | 'loading' } | Outcome;
export function Recommendations({ confirmed }: { confirmed: Confirmed }) {
  const [state, setState] = useState<State>({ status: 'idle' });
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  async function calculate() {
    if (pending.current) return;
    const controller = new AbortController();
    pending.current = controller;
    setState({ status: 'loading' });
    try {
      const result = await requestRecommendations(confirmed, controller.signal);
      if (!controller.signal.aborted) setState(result);
    } catch {
      if (!controller.signal.aborted) setState({ status: 'failed' });
    } finally {
      pending.current = null;
    }
  }
  return (
    <section className="risk-analysis comparison" aria-label="성향별 추천">
      <h4>투자 성향별 추천</h4>
      <p>
        일간 수익률의 앞 80%를 사용해 기존 종목의 비중을 비례해서 줄이고 ETF 한 종목을 10%, 15%,
        20%씩 편입해 봅니다. 이후 기간에는 선정한 종목과 비중을 그대로 검증합니다.
      </p>
      <p className="market-note">
        선정 기간에 ETF 자체 수익률이 0% 이상이고, 같은 비중을 현금으로 둔 조합보다 누적 수익률이
        같거나 높으면서 최대 낙폭이 작은 조합만 추천합니다. 위험 목표와 관계없이 수익률과 최대
        낙폭으로 순위를 정합니다. 과거 성과는 미래 성과를 보장하지 않습니다.
      </p>
      <button type="button" disabled={state.status === 'loading'} onClick={() => void calculate()}>
        {state.status === 'loading' ? '계산 중…' : '추천 조합 계산'}
      </button>
      {state.status === 'loading' && (
        <p role="status">시세를 조회하고 세 가지 성향별 조합을 계산하고 있습니다.</p>
      )}
      {state.status === 'failed' && (
        <p role="alert">
          {state.message ?? '추천 결과를 불러오지 못했습니다. 다시 시도해 주세요.'}
        </p>
      )}
      {state.status === 'loaded' && <Results report={state.report} />}
    </section>
  );
}
function Results({ report }: { report: RecommendationReport }) {
  const [profile, setProfile] = useState<Recommendation['profile']>();
  const { status, recommendations, pools, selectionPeriod, validationPeriod } = report;
  const selected = recommendations.find((item) => item.profile === profile);
  const backtestHref =
    status === 'OK'
      ? recommendedBacktestHref({
          selectionEnd: selectionPeriod.endDate,
          mixes: recommendations.map((item) => ({
            name: labels[item.profile][0],
            allocations: item.selection.positions.flatMap((position) =>
              position.kind === 'ASSET' && position.symbol
                ? [{ symbol: position.symbol, weightPercent: position.weightPercent }]
                : [],
            ),
          })),
        })
      : null;
  return (
    <>
      <p role="status">
        {status === 'NO_MATCH'
          ? '적합한 후보가 없습니다. 분석 기간이나 비중 조건을 변경해 보세요.'
          : status === 'INSUFFICIENT_DATA'
            ? '후보 ETF의 가격 데이터가 부족합니다. 다른 분석 기간을 선택해 주세요.'
            : '세 가지 성향을 비교하고 상세히 볼 조합을 선택하세요. 같은 조합이 여러 성향에 선정될 수 있습니다.'}
      </p>
      <p className="market-note">
        선정 {selectionPeriod.startDate} ~ {selectionPeriod.endDate} · 검증{' '}
        {validationPeriod.startDate} ~ {validationPeriod.endDate}
      </p>
      <ul>
        {pools.map((pool) => (
          <li key={pool.size}>
            후보 {pool.size}개 중 평가 가능 {pool.available}종목 · 기준 통과 {pool.qualified}조합
          </li>
        ))}
      </ul>
      {status === 'OK' && (
        <div className="recommendations">
          {recommendations.map((item) => {
            const [label, reason] = labels[item.profile];
            const diff = item.selection.versusMatchedCash;
            return (
              <article key={item.profile} aria-label={label}>
                <h5>{label}</h5>
                <strong>
                  {item.symbol} {item.weightPercent}%
                </strong>
                <p>{reason}</p>
                <p className="market-note">
                  수익률 {item.returnRank}위 · 낙폭 감소 {item.drawdownRank}위
                </p>
                <dl>
                  <div>
                    <dt>선정 수익률</dt>
                    <dd>{percent.format(item.selection.metrics.cumulativeReturn)}</dd>
                  </div>
                  <div>
                    <dt>선정 최대 낙폭</dt>
                    <dd>{percent.format(item.selection.metrics.maxDrawdown.value)}</dd>
                  </div>
                  <div>
                    <dt>검증 수익률</dt>
                    <dd>
                      {item.validation
                        ? percent.format(item.validation.metrics.cumulativeReturn)
                        : '데이터 부족'}
                    </dd>
                  </div>
                  <div>
                    <dt>검증 최대 낙폭</dt>
                    <dd>
                      {item.validation
                        ? percent.format(item.validation.metrics.maxDrawdown.value)
                        : '데이터 부족'}
                    </dd>
                  </div>
                </dl>
                <p className="market-note">
                  선정 시 현금 대비 수익률 {points.format(diff.cumulativeReturnPoints)}%p · 최대
                  낙폭 {points.format(diff.maxDrawdownPoints)}%p
                </p>
                <button
                  type="button"
                  aria-pressed={selected === item}
                  onClick={() => setProfile(item.profile)}
                >
                  {label} 선택
                </button>
              </article>
            );
          })}
        </div>
      )}
      {backtestHref && (
        <p>
          <a className="action" href={backtestHref}>
            추천 조합을 백테스트로 비교
          </a>
        </p>
      )}
      {selected && (
        <>
          <h4>
            {labels[selected.profile][0]} · {selected.symbol} {selected.weightPercent}% 편입
          </h4>
          <SavePlanLink
            name={`${labels[selected.profile][0]} ${selected.symbol} ${selected.weightPercent}%`}
            positions={selected.selection.positions.flatMap((position) =>
              position.kind === 'ASSET' && position.symbol
                ? [{ symbol: position.symbol, weightPercent: position.weightPercent }]
                : [],
            )}
          />
          <p className="market-note">
            저장하는 것은 목표 비중뿐이며 실제 매수로 기록되지 않습니다.
          </p>
          <h5>{selected.symbol} 자체 장기 성과</h5>
          <p className="market-note">선정 종료일 기준, 배당을 제외한 주가로 계산했습니다.</p>
          {selected.longTerm.map((row) => (
            <p key={row.years}>
              {row.years}년 ·{' '}
              {row.cumulativeReturn === null || row.maxDrawdown === null ? (
                '데이터 부족'
              ) : (
                <>
                  누적 수익률 {percent.format(row.cumulativeReturn)} · 최대 낙폭{' '}
                  {percent.format(row.maxDrawdown)}
                </>
              )}
            </p>
          ))}
          <h5>선정 기간 편입 전후</h5>
          <ComparisonResults
            report={{
              dataPeriod: selectionPeriod,
              base: report.selectionBase,
              scenarios: [{ ...selected.selection, name: selected.symbol }],
            }}
          />
          <h5>이후 검증 기간 편입 전후</h5>
          {selected.validation ? (
            <ComparisonResults
              report={{
                dataPeriod: validationPeriod,
                base: report.validationBase,
                scenarios: [{ ...selected.validation, name: selected.symbol }],
              }}
            />
          ) : (
            <p>검증 기간의 가격 데이터가 부족합니다. 선정 결과만 표시합니다.</p>
          )}
        </>
      )}
    </>
  );
}

// The selected composition as an investment plan; a plan holds up to 40 assets and totals exactly 100%.
function SavePlanLink({
  name,
  positions,
}: {
  name: string;
  positions: readonly { symbol: string; weightPercent: number }[];
}) {
  const path = planPath(name, positions);
  if (path === null) {
    return <p>이 조합은 종목이 40개를 넘어 투자 계획으로 저장할 수 없습니다.</p>;
  }
  return (
    <p>
      <a className="action" href={'#' + path}>
        이 조합을 투자 계획으로 저장
      </a>
    </p>
  );
}
