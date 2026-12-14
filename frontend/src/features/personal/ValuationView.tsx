import type { HoldingRow, Valuation } from './portfolioApi';

const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' });
const price = new Intl.NumberFormat('en-US', {
  style: 'currency',
  currency: 'USD',
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
});
const amount = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 8 });
const ratio = new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 4,
});
const signed = new Intl.NumberFormat('en-US', {
  style: 'currency',
  currency: 'USD',
  signDisplay: 'exceptZero',
});

export const money = (value: number | null) => (value === null ? '—' : usd.format(value));
export const percentText = (value: number | null) =>
  value === null
    ? '—'
    : `${new Intl.NumberFormat('ko-KR', { minimumFractionDigits: 2, maximumFractionDigits: 2, signDisplay: 'exceptZero' }).format(value)}%`;
const weightText = (value: number | null) =>
  value === null
    ? '—'
    : `${new Intl.NumberFormat('ko-KR', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(value)}%`;

function priceText(row: HoldingRow) {
  if (row.price === null) return '가격 없음';
  return row.stalePrice
    ? `${price.format(row.price)} (${row.priceDate} 종가)`
    : price.format(row.price);
}

// The valuation of one portfolio or of the consolidated holdings: totals, the holdings, sectors and concentration.
export function ValuationView({ valuation, label }: { valuation: Valuation; label: string }) {
  const { totals, holdings, sectors, concentration, unpriced } = valuation;
  return (
    <div className="risk-analysis">
      {unpriced.length > 0 && (
        <p role="alert">
          가격 데이터를 찾지 못한 종목({unpriced.join(', ')})은 평가금액·수익률·비중 계산에서
          제외했습니다. 매입금액만 표시합니다.
        </p>
      )}
      <dl className="risk-summary">
        <div>
          <dt>총 매입금액</dt>
          <dd>{money(totals.cost)}</dd>
        </div>
        <div>
          <dt>총 평가금액</dt>
          <dd>{money(totals.marketValue)}</dd>
        </div>
        <div>
          <dt>평가손익</dt>
          <dd>{signed.format(totals.unrealizedPnl)}</dd>
        </div>
        <div>
          <dt>수익률</dt>
          <dd>{percentText(totals.returnPercent)}</dd>
        </div>
      </dl>
      <h5>{label} 보유 종목</h5>
      <div className="table-scroll" tabIndex={0}>
        <table aria-label={`${label} 보유 종목`}>
          <thead>
            <tr>
              <th scope="col">종목</th>
              <th scope="col">업종</th>
              <th scope="col">수량</th>
              <th scope="col">평균 매입가</th>
              <th scope="col">현재가</th>
              <th scope="col">평가금액</th>
              <th scope="col">평가손익</th>
              <th scope="col">수익률</th>
              <th scope="col">비중</th>
            </tr>
          </thead>
          <tbody>
            {holdings.map((row) => (
              <tr key={row.symbol}>
                <th scope="row">{row.symbol}</th>
                <td>{row.sector}</td>
                <td>{amount.format(row.quantity)}</td>
                <td>{price.format(row.averagePrice)}</td>
                <td>{priceText(row)}</td>
                <td>{money(row.marketValue)}</td>
                <td>{row.unrealizedPnl === null ? '—' : signed.format(row.unrealizedPnl)}</td>
                <td>{percentText(row.returnPercent)}</td>
                <td>{weightText(row.weightPercent)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {sectors.length > 0 && (
        <>
          <h5>{label} 업종 비중</h5>
          <div className="table-scroll" tabIndex={0}>
            <table aria-label={`${label} 업종 비중`}>
              <thead>
                <tr>
                  <th scope="col">업종</th>
                  <th scope="col">평가금액</th>
                  <th scope="col">비중</th>
                </tr>
              </thead>
              <tbody>
                {sectors.map((row) => (
                  <tr key={row.sector}>
                    <th scope="row">{row.sector}</th>
                    <td>{money(row.marketValue)}</td>
                    <td>{weightText(row.weightPercent)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
      {concentration.topSymbol && (
        <p className="market-note">
          최대 비중 종목은 {concentration.topSymbol.symbol}(
          {weightText(concentration.topSymbol.weightPercent)})
          {concentration.topSector &&
            `, 최대 비중 업종은 ${concentration.topSector.sector}(${weightText(concentration.topSector.weightPercent)})`}
          입니다.
          {concentration.symbolHerfindahl !== null &&
            ` 종목 집중도(허핀달 지수) ${ratio.format(concentration.symbolHerfindahl)}`}
          {concentration.sectorHerfindahl !== null &&
            `, 업종 집중도 ${ratio.format(concentration.sectorHerfindahl)}`}
          {concentration.symbolHerfindahl !== null && ' (0에 가까울수록 분산, 1에 가까울수록 집중)'}
        </p>
      )}
    </div>
  );
}
