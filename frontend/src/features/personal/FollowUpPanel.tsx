import { useState } from 'react';
import { useAuth } from '../auth/index';
import { loadFollowUp, type FollowUp } from './historyApi';
import { gap, percent, usd, when, weight } from './format';

type State =
  | { status: 'idle' }
  | { status: 'loading' }
  | { status: 'ready'; data: FollowUp }
  | { status: 'rejected'; message: string }
  | { status: 'failed' };

const COLORS = { kept: '#a55417', changed: '#225e96' };

// What one change turned out to be worth, asked for only when the person opens it: the composition before the change,
// kept as it was, against the composition after it, over the same days.
export function FollowUpPanel({
  portfolioId,
  revision,
}: {
  portfolioId: string;
  revision: number;
}) {
  const { signedOut } = useAuth();
  const [state, setState] = useState<State>({ status: 'idle' });

  async function open() {
    setState({ status: 'loading' });
    try {
      const outcome = await loadFollowUp(portfolioId, revision, new AbortController().signal);
      if (outcome.status === 'ok') setState({ status: 'ready', data: outcome.data });
      else if (outcome.status === 'signedOut') signedOut();
      else if (outcome.status === 'rejected')
        setState({
          status: 'rejected',
          // The generic text asks for another period or symbols, which this comparison does not let anyone choose.
          message:
            outcome.code === 'ANALYSIS_INSUFFICIENT_DATA'
              ? '변경 이후 비교할 거래일이 아직 부족합니다. 변경 후 21거래일 이상 지난 뒤 다시 확인해 주세요.'
              : outcome.message,
        });
      else setState({ status: 'failed' });
    } catch {
      setState({ status: 'failed' });
    }
  }

  if (state.status === 'idle') {
    return (
      <button type="button" className="secondary-button" onClick={() => void open()}>
        변경 후 성과 보기
      </button>
    );
  }
  if (state.status === 'loading') return <p role="status">변경 후 성과를 계산하는 중입니다.</p>;
  if (state.status === 'rejected') {
    return (
      <p role="alert" className="field-error">
        {state.message}
      </p>
    );
  }
  if (state.status === 'failed') {
    return (
      <div>
        <p role="alert">변경 후 성과를 계산하지 못했습니다. 잠시 후 다시 시도해 주세요.</p>
        <button type="button" className="secondary-button" onClick={() => void open()}>
          다시 시도
        </button>
      </div>
    );
  }
  return <Comparison data={state.data} />;
}

function Comparison({ data }: { data: FollowUp }) {
  const { report } = data;
  const quantity = report.basis === 'QUANTITY';
  const rows: [string, string, string, string][] = [
    [
      '누적 수익률',
      percent.format(report.kept.metrics.cumulativeReturn),
      percent.format(report.changed.metrics.cumulativeReturn),
      gap(report.difference.cumulativeReturnPoints),
    ],
    [
      '연환산 변동성',
      percent.format(report.kept.metrics.annualizedVolatility),
      percent.format(report.changed.metrics.annualizedVolatility),
      gap(report.difference.annualizedVolatilityPoints),
    ],
    [
      '최대 낙폭',
      percent.format(report.kept.metrics.maxDrawdown.value),
      percent.format(report.changed.metrics.maxDrawdown.value),
      gap(report.difference.maxDrawdownPoints),
    ],
  ];
  if (quantity) {
    // The two compositions hold different amounts after a trade, so dollar amounts are shown side by side but not
    // subtracted: only the rates above say which composition did better.
    rows.push(
      [
        '기준일 평가금액',
        usd.format(report.kept.baseValue ?? 0),
        usd.format(report.changed.baseValue ?? 0),
        '—',
      ],
      [
        '기간 말 평가금액',
        usd.format(report.kept.endValue ?? 0),
        usd.format(report.changed.endValue ?? 0),
        '—',
      ],
      [
        '기간 손익',
        usd.format(report.kept.profitLoss ?? 0),
        usd.format(report.changed.profitLoss ?? 0),
        '—',
      ],
    );
  }
  return (
    <section className="risk-analysis" aria-label={`변경 ${data.revision} 이후 성과`}>
      <h4>변경 후 성과 비교</h4>
      <p>
        {report.baseDate} 종가부터 {report.endDate}까지 · 거래일 {report.tradingDays}일 ·{' '}
        {report.endReason === 'NEXT_CHANGE'
          ? '다음 변경 직전까지 비교했습니다.'
          : '지금까지 완료된 마지막 거래일까지 비교했습니다.'}
      </p>
      <p className="market-note">
        {quantity
          ? `기준일 종가로 평가한 변경 전 보유 수량(${usd.format(report.kept.baseValue ?? 0)})을 그대로 둔 경우와, 변경 후 수량으로 같은 기간 보유한 경우를 비교합니다. 변경으로 순 매매금액이 ${usd.format(report.netTrade ?? 0)}(양수는 순매수)여서 투입 금액이 달라지므로 금액은 나란히 보여 주되 빼지 않고 수익률·변동성·낙폭으로 비교합니다.`
          : '변경 전 목표 비중을 기준일에 맞춘 뒤 그대로 둔 경우와, 변경 후 목표 비중을 기준일에 맞춘 경우를 비교합니다.'}{' '}
        기준일 이후 가격만 사용하며 변경 시점에 알 수 없던 정보는 쓰지 않습니다.
      </p>
      <div className="table-scroll" tabIndex={0}>
        <table aria-label="변경 전 구성 유지와 실제 변경 구성 비교">
          <thead>
            <tr>
              <th scope="col">항목</th>
              <th scope="col">변경 전 구성 유지(가상)</th>
              <th scope="col">실제 변경 구성</th>
              <th scope="col">차이(변경 − 유지)</th>
            </tr>
          </thead>
          <tbody>
            {rows.map(([label, kept, changed, difference]) => (
              <tr key={label}>
                <th scope="row">{label}</th>
                <td>{kept}</td>
                <td>{changed}</td>
                <td>{difference}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <ValueChart values={report.values} />
      <p>
        <span style={{ color: COLORS.kept }} aria-hidden="true">
          ●{' '}
        </span>
        변경 전 구성 유지 ·{' '}
        <span style={{ color: COLORS.changed }} aria-hidden="true">
          ●{' '}
        </span>
        실제 변경 구성 (기준일 = 100)
      </p>
      <details>
        <summary>비교한 구성</summary>
        <p>
          변경 전:{' '}
          {report.kept.positions
            .map((item) => `${item.symbol} ${weight.format(item.weightPercent)}%`)
            .join(', ')}
        </p>
        <p>
          변경 후:{' '}
          {report.changed.positions
            .map((item) => `${item.symbol} ${weight.format(item.weightPercent)}%`)
            .join(', ')}
        </p>
      </details>
      <p className="market-note" role="note">
        지난 기간의 결과이며 앞으로의 수익을 보장하지 않습니다. 이 결과로 매매나 목표 변경이
        자동으로 이루어지지 않습니다. 변경 시각 {when(data.changedAt)}
      </p>
    </section>
  );
}

function ValueChart({ values }: { values: FollowUp['report']['values'] }) {
  const width = 760;
  const height = 220;
  const inset = 24;
  const all = values.flatMap((point) => [point.kept, point.changed]);
  const low = Math.min(...all);
  const high = Math.max(...all);
  const span = high - low || 1;
  const last = Math.max(values.length - 1, 1);
  const x = (index: number) => inset + (index / last) * (width - 2 * inset);
  const y = (value: number) => height - inset - ((value - low) / span) * (height - 2 * inset);
  const line = (pick: (point: (typeof values)[number]) => number) =>
    values.map((point, index) => `${x(index).toFixed(1)},${y(pick(point)).toFixed(1)}`).join(' ');
  const first = values[0];
  const end = values[values.length - 1];
  return (
    <svg
      viewBox={`0 0 ${width} ${height}`}
      style={{ width: '100%', maxWidth: width }}
      role="img"
      aria-label={`${first.date}부터 ${end.date}까지 기준일을 100으로 한 가치 추이. 변경 전 구성 유지 ${end.kept.toFixed(2)}, 실제 변경 구성 ${end.changed.toFixed(2)}`}
    >
      <polyline fill="none" stroke={COLORS.kept} strokeWidth="2" points={line((p) => p.kept)} />
      <polyline
        fill="none"
        stroke={COLORS.changed}
        strokeWidth="2"
        points={line((p) => p.changed)}
      />
      <text x={inset} y={14} fontSize="11" fill="#4d656b">
        {high.toFixed(2)}
      </text>
      <text x={inset} y={height - 6} fontSize="11" fill="#4d656b">
        {low.toFixed(2)} · {first.date} ~ {end.date}
      </text>
    </svg>
  );
}
