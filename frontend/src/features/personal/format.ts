// Number and date text shared by the history screens; ratios are fractions, differences are percentage points.
export const percent = new Intl.NumberFormat('ko-KR', {
  style: 'percent',
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});
export const weight = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 });
export const amount = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 8 });
export const usd = new Intl.NumberFormat('ko-KR', { style: 'currency', currency: 'USD' });
const points = new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
  signDisplay: 'exceptZero',
});

export const gap = (value: number) => `${points.format(value)}%p`;

const moment = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium',
  timeStyle: 'short',
  timeZone: 'Asia/Seoul',
});

export function when(instant: string) {
  const date = new Date(instant);
  return Number.isNaN(date.getTime()) ? instant : moment.format(date);
}
