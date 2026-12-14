import { useEffect, useRef, useState } from 'react';
import { cadences, type Report, type Result } from './backtestApi';

const colors = ['#225e96', '#a55417', '#137359', '#7652a5', '#a03458', '#4d656b'];
const usd = new Intl.NumberFormat('ko-KR', { style: 'currency', currency: 'USD' });
const percent = new Intl.NumberFormat('ko-KR', { style: 'percent', maximumFractionDigits: 2 });

export function BacktestResults({ report }: { report: Report }) {
  const [day, setDay] = useState(report.dataPeriod.tradingDays - 1);
  const results = report.strategies;
  const date = results[0].values[day].date;
  return (
    <section className="risk-analysis" aria-label="백테스트 결과" aria-live="polite">
      <h3>백테스트 결과</h3>
      <p>
        {report.dataPeriod.startDate} ~ {report.dataPeriod.endDate} ·{' '}
        {report.dataPeriod.tradingDays}개 거래일 · USD
      </p>
      <div className="table-scroll" tabIndex={0}>
        <table aria-label="전략별 성과 비교">
          <thead>
            <tr>
              <th scope="col">조합</th>
              <th scope="col">최종 자산</th>
              <th scope="col">투자 원금</th>
              <th scope="col">손익</th>
              <th scope="col">시간가중 수익률</th>
              <th scope="col">최대 낙폭</th>
            </tr>
          </thead>
          <tbody>
            {results.map((item, index) => (
              <tr key={index}>
                <th scope="row">{item.name}</th>
                <td>{usd.format(item.finalValue)}</td>
                <td>{usd.format(item.investedCapital)}</td>
                <td>{usd.format(item.profitLoss)}</td>
                <td>{percent.format(item.timeWeightedReturn)}</td>
                <td>{percent.format(item.maxDrawdown)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <h4>자산 가치 추이</h4>
      <ValueChart results={results} day={day} />
      <label>
        조회 거래일: {date}
        <input
          type="range"
          min="0"
          max={report.dataPeriod.tradingDays - 1}
          value={day}
          aria-valuetext={date}
          onChange={(event) => setDay(Number(event.target.value))}
        />
      </label>
      <ul>
        {results.map((item, index) => (
          <li key={index}>
            <span style={{ color: colors[index] }} aria-hidden="true">
              ●{' '}
            </span>
            {item.name} · {usd.format(item.values[day].value)}
          </li>
        ))}
      </ul>
      <details>
        <summary>조합별 종목·비중 및 운용 조건</summary>
        <ul>
          {results.map((item, index) => (
            <li key={index}>
              <strong>{item.name}</strong> · 초기 {usd.format(item.initialInvestment)} · 매월{' '}
              {usd.format(item.monthlyContribution)} · 리밸런싱 {cadences[item.rebalance]}
              <ul>
                {item.allocations.map((row) => (
                  <li key={row.symbol}>
                    {row.symbol} {row.weightPercent}%
                  </li>
                ))}
              </ul>
            </li>
          ))}
        </ul>
      </details>
    </section>
  );
}

function ValueChart({ results, day }: { results: Result[]; day: number }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const element = canvas.current;
    const context = element?.getContext('2d');
    if (!element || !context) return;
    const { width, height } = element;
    const inset = 18;
    const max = Math.max(1, ...results.flatMap((item) => item.values.map((point) => point.value)));
    const lastIndex = results[0].values.length - 1;
    const x = (index: number) => inset + (index / lastIndex) * (width - 2 * inset);
    const y = (value: number) => height - inset - (value / max) * (height - 2 * inset);
    context.clearRect(0, 0, width, height);
    context.strokeStyle = '#8b98a6';
    context.beginPath();
    context.moveTo(x(0), 0);
    context.lineTo(x(0), y(0));
    context.lineTo(x(lastIndex), y(0));
    context.moveTo(x(day), inset);
    context.lineTo(x(day), y(0));
    context.stroke();
    context.lineWidth = 2;
    results.forEach((item, index) => {
      context.strokeStyle = colors[index];
      context.beginPath();
      context.moveTo(x(0), y(item.values[0].value));
      item.values.forEach((point, position) => context.lineTo(x(position), y(point.value)));
      context.stroke();
    });
    context.lineWidth = 1;
  }, [results, day]);

  return (
    <canvas
      ref={canvas}
      width={760}
      height={220}
      style={{ width: '100%', maxWidth: 760 }}
      aria-hidden="true"
    />
  );
}
