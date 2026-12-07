import { useEffect, useRef, useState } from 'react';
import type { Confirmed } from './conditionsModel';
import { requestRisk, type RiskOutcome } from './riskApi';
import type { RiskReport } from './riskModel';

type State = { status: 'idle' } | { status: 'loading' } | RiskOutcome;

const percent = new Intl.NumberFormat('ko-KR', {
  style: 'percent',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
const coefficient = new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
const weight = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
const count = new Intl.NumberFormat('ko-KR');

const ratio = (value: number | null) => (value === null ? '—' : percent.format(value));

// Shown under the confirmed conditions. The parent mounts it per confirmation, so a new
// confirmation always starts without the previous report.
export function RiskAnalysis({ confirmed }: { confirmed: Confirmed }) {
  const [state, setState] = useState<State>({ status: 'idle' });
  const pending = useRef<AbortController | undefined>(undefined);
  useEffect(() => () => pending.current?.abort(), []);

  async function run() {
    if (pending.current) return;
    const controller = new AbortController();
    pending.current = controller;
    setState({ status: 'loading' });
    let outcome: RiskOutcome;
    try {
      outcome = await requestRisk(confirmed, controller.signal);
    } catch {
      outcome = { status: 'failed' };
    }
    if (pending.current === controller) pending.current = undefined;
    if (!controller.signal.aborted) setState(outcome);
  }

  const loading = state.status === 'loading';
  return (
    <section className="risk-analysis" aria-label="포트폴리오 위험 분석">
      <h4>포트폴리오 위험 분석</h4>
      <p className="market-note">
        확정된 비중을 매 거래일 유지한다고 가정해, 분할·병합을 반영한 일별 종가(배당 제외)로 완료된
        거래일의 위험을 계산합니다. 시세를 불러오는 데 시간이 걸릴 수 있습니다.
      </p>
      <div className="actions">
        <button type="button" disabled={loading} onClick={() => void run()}>
          {loading ? '분석 중…' : state.status === 'idle' ? '위험 분석 실행' : '다시 분석'}
        </button>
      </div>
      <div aria-live="polite">
        {loading && <p>시세를 불러와 위험을 계산하고 있습니다…</p>}
        {state.status === 'insufficient' && <Insufficient errors={state.errors} />}
        {state.status === 'failed' && (
          <p role="alert">
            {state.message ??
              '위험 분석을 하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.'}
          </p>
        )}
        {state.status === 'loaded' && <Report report={state.report} />}
      </div>
    </section>
  );
}

function Insufficient({ errors }: { errors: Array<{ field: string; message: string }> }) {
  return (
    <div role="alert" className="risk-insufficient">
      <p>
        분석에 필요한 가격 데이터가 부족해 결과를 계산하지 않았습니다. 분석 기간이나 종목을 바꿔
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

function Report({ report }: { report: RiskReport }) {
  const { dataPeriod, portfolio, crashDays, coDecline } = report;
  const { maxDrawdown } = portfolio;
  return (
    <div className="risk-report">
      <p className="market-note">
        {dataPeriod.startDate} ~ {dataPeriod.endDate}, 거래일 {count.format(dataPeriod.tradingDays)}
        일(일간 수익률 {count.format(dataPeriod.returnDays)}개) 기준입니다. 과거 데이터를 이용한
        계산이며 미래 성과를 보장하지 않습니다.
      </p>
      <h5>포트폴리오 요약</h5>
      <dl className="risk-summary">
        <div>
          <dt>누적 수익률</dt>
          <dd>{ratio(portfolio.cumulativeReturn)}</dd>
        </div>
        <div>
          <dt>연환산 변동성</dt>
          <dd>{ratio(portfolio.annualizedVolatility)}</dd>
        </div>
        <div>
          <dt>최대 낙폭</dt>
          <dd>
            {ratio(maxDrawdown.value)}
            {maxDrawdown.peakDate && maxDrawdown.troughDate && (
              <span className="market-note">
                {' '}
                ({maxDrawdown.peakDate} 고점 → {maxDrawdown.troughDate} 저점)
              </span>
            )}
          </dd>
        </div>
      </dl>

      <h5>급락일</h5>
      {crashDays.count === 0 ? (
        <p>하락한 거래일이 없어 급락일이 없습니다.</p>
      ) : (
        <p>
          포트폴리오 일간 수익률 하위 10%({ratio(crashDays.boundary)} 이하)인 하락일{' '}
          {crashDays.count}일의 평균 수익률은 {ratio(crashDays.averageReturn)}이고, 가장 큰 하락은{' '}
          {crashDays.worstDate}의 {ratio(crashDays.worstReturn)}입니다.
        </p>
      )}

      <h5>동반 하락</h5>
      {coDecline === null ? (
        <p>종목이 하나라 동반 하락을 계산하지 않습니다.</p>
      ) : (
        <p>
          모든 종목이 같은 날 하락한 거래일은 {coDecline.days}일로, 전체 수익률 관측일의{' '}
          {ratio(coDecline.ratio)}입니다.
        </p>
      )}

      <h5>종목별 위험</h5>
      <div className="table-scroll" tabIndex={0}>
        <table className="risk-holdings" aria-label="종목별 위험 지표">
          <thead>
            <tr>
              <th scope="col">종목</th>
              <th scope="col">비중</th>
              <th scope="col">업종·분류</th>
              <th scope="col">누적 수익률</th>
              <th scope="col">연환산 변동성</th>
              <th scope="col">최대 낙폭</th>
              <th scope="col">급락일 평균 수익률</th>
              <th scope="col">급락일 하락 비율</th>
            </tr>
          </thead>
          <tbody>
            {report.holdings.map((item) => (
              <tr key={item.symbol}>
                <th scope="row">{item.symbol}</th>
                <td>{weight.format(item.weightPercent)}%</td>
                <td>{item.sector}</td>
                <td>{ratio(item.cumulativeReturn)}</td>
                <td>{ratio(item.annualizedVolatility)}</td>
                <td>{ratio(item.maxDrawdown)}</td>
                <td>{ratio(item.crashDayAverageReturn)}</td>
                <td>{ratio(item.crashDayDeclineRatio)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <h5>종목 간 상관관계</h5>
      <Correlation correlation={report.correlation} />

      <h5>업종 집중도</h5>
      <SectorConcentration concentration={report.sectorConcentration} />
    </div>
  );
}

function Correlation({ correlation }: { correlation: RiskReport['correlation'] }) {
  const { symbols, matrix, averagePairwise } = correlation;
  return (
    <>
      <p>
        {averagePairwise === null
          ? symbols.length < 2
            ? '종목이 하나라 상관관계를 계산하지 않습니다.'
            : '수익률이 변하지 않은 종목이 있어 평균 상관계수를 계산하지 않습니다.'
          : `종목 쌍의 평균 상관계수는 ${coefficient.format(averagePairwise)}입니다.`}{' '}
        1에 가까울수록 같은 방향으로 움직입니다.
      </p>
      {symbols.length > 1 && (
        <div className="table-scroll" tabIndex={0}>
          <table aria-label="종목 간 상관계수">
            <thead>
              <tr>
                <td />
                {symbols.map((symbol) => (
                  <th scope="col" key={symbol}>
                    {symbol}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {symbols.map((symbol, row) => (
                <tr key={symbol}>
                  <th scope="row">{symbol}</th>
                  {matrix[row].map((value, column) => (
                    <td key={symbols[column]}>
                      {value === null ? '—' : coefficient.format(value)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
}

function SectorConcentration({
  concentration,
}: {
  concentration: RiskReport['sectorConcentration'];
}) {
  const { sectors, largestSector, herfindahlIndex } = concentration;
  return (
    <>
      <p>
        가장 큰 비중은 {largestSector.sector} {weight.format(largestSector.weightPercent)}%이고,
        허핀달 지수는 {coefficient.format(herfindahlIndex)}입니다. 지수가 1에 가까울수록 한 업종에
        몰려 있습니다.
      </p>
      <ul className="analysis-symbols">
        {sectors.map((item) => (
          <li key={item.sector}>
            <span>{item.sector}</span>
            <span>{weight.format(item.weightPercent)}%</span>
          </li>
        ))}
      </ul>
    </>
  );
}
