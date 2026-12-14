import type { FieldError } from '../../shared/apiError';
import { parseSymbol } from '../../shared/symbols';
import type { ItemInput, PortfolioKind } from './portfolioApi';

export const MAX_NAME_LENGTH = 40;
export const MAX_ITEMS = 40;

// One line of a form, as typed. A plan line uses `weight`; a holding line uses `quantity` and `price`.
export type Line = { key: number; symbol: string; weight: string; quantity: string; price: string };
export type LineField = 'symbol' | 'weight' | 'quantity' | 'price';
export type LineErrors = Partial<Record<LineField, string>>;

export type FormErrors = { name?: string; list?: string; lines: LineErrors[]; rest: string[] };
export const noErrors = (count: number): FormErrors => ({
  lines: Array.from({ length: count }, () => ({})),
  rest: [],
});

export function emptyLine(key: number): Line {
  return { key, symbol: '', weight: '', quantity: '', price: '' };
}

export function normalizeSymbol(value: string) {
  return value.trim().toUpperCase();
}

const SIGNIFICANT_DIGITS = 15;

// A decimal typed with a point, at most `places` places and within (0, max]; the number or the message shown under
// the input (which its label already names).
function decimal(text: string, places: number, max: number): number | string {
  const value = text.trim();
  if (value === '') return '값을 입력해 주세요.';
  if (!/^\d+(\.\d+)?$/.test(value)) return '숫자로 입력해 주세요.';
  const [integer, fraction = ''] = value.split('.');
  if (fraction.length > places) return `소수점 ${places}자리까지 입력할 수 있습니다.`;
  // A number keeps about fifteen significant digits exactly; more would be saved as something else than typed.
  if ((integer + fraction).replace(/^0+/, '').replace(/0+$/, '').length > SIGNIFICANT_DIGITS) {
    return `유효숫자는 ${SIGNIFICANT_DIGITS}자리까지 입력할 수 있습니다.`;
  }
  const number = Number(value);
  if (number <= 0) return '0보다 커야 합니다.';
  if (number > max) return '값이 너무 큽니다.';
  return number;
}

// The number as a plain decimal: the shortest text that reads back as the same number, which is what was typed
// (JavaScript writes 1e-8 for 0.00000001, so only such values are spelled out).
export function plain(value: number): string {
  const text = String(value);
  return /e/i.test(text) ? value.toFixed(8).replace(/\.?0+$/, '') : text;
}

export const parseWeight = (text: string) => decimal(text, 2, 100);
export const parseQuantity = (text: string) => decimal(text, 8, 999_999_999_999);
export const parsePrice = (text: string) => decimal(text, 4, 1_000_000_000);

export function validateName(name: string): string | undefined {
  const value = name.trim();
  if (value === '') return '이름을 입력해 주세요.';
  if ([...value].length > MAX_NAME_LENGTH)
    return `이름은 ${MAX_NAME_LENGTH}자까지 입력할 수 있습니다.`;
  return undefined;
}

function symbolMessage(lines: readonly Line[], index: number): string | undefined {
  const symbol = normalizeSymbol(lines[index].symbol);
  if (symbol === '') return '종목 티커를 입력해 주세요.';
  if (parseSymbol(symbol) === null) return '올바른 티커를 입력해 주세요.';
  if (lines.findIndex((line) => normalizeSymbol(line.symbol) === symbol) !== index) {
    return '이미 입력한 종목입니다.';
  }
  return undefined;
}

export type Checked = { errors: FormErrors; items: ItemInput[] | null };

// Checks a plan or a list of holdings the way the server will, so most mistakes show before a request is made.
export function checkForm(
  kind: PortfolioKind,
  name: string | null,
  lines: readonly Line[],
): Checked {
  const errors = noErrors(lines.length);
  if (name !== null) errors.name = validateName(name);
  if (lines.length === 0) errors.list = '종목을 한 개 이상 입력해 주세요.';
  if (lines.length > MAX_ITEMS) errors.list = `종목은 ${MAX_ITEMS}개까지 입력할 수 있습니다.`;
  const items: ItemInput[] = [];
  let hundredths = 0;
  lines.forEach((line, index) => {
    const lineErrors = errors.lines[index];
    lineErrors.symbol = symbolMessage(lines, index);
    const item: ItemInput = { symbol: normalizeSymbol(line.symbol) };
    if (kind === 'PLAN') {
      const weight = parseWeight(line.weight);
      if (typeof weight === 'string') lineErrors.weight = weight;
      else {
        item.targetWeightPercent = weight;
        hundredths += Math.round(weight * 100);
      }
    } else {
      const quantity = parseQuantity(line.quantity);
      const price = parsePrice(line.price);
      if (typeof quantity === 'string') lineErrors.quantity = quantity;
      else item.quantity = quantity;
      if (typeof price === 'string') lineErrors.price = price;
      else item.averagePrice = price;
    }
    items.push(item);
  });
  if (
    kind === 'PLAN' &&
    lines.length > 0 &&
    !errors.lines.some((line) => line.weight) &&
    hundredths !== 10000
  ) {
    errors.list = `목표 비중의 합계는 100%여야 합니다. 현재 ${hundredths / 100}%입니다.`;
  }
  const failed =
    errors.name !== undefined ||
    errors.list !== undefined ||
    errors.lines.some((line) => Object.values(line).some(Boolean));
  return { errors, items: failed ? null : items };
}

const FIELD_OF: Record<string, LineField> = {
  symbol: 'symbol',
  weightPercent: 'weight',
  targetWeightPercent: 'weight',
  quantity: 'quantity',
  averagePrice: 'price',
};

// Puts the server's field errors under the inputs they name (`items[1].symbol`, `holdings[0].quantity`); the ones that
// name no input become general notices.
export function placeServerErrors(
  errors: readonly FieldError[],
  count: number,
  listName: 'items' | 'holdings' | 'candidates',
): FormErrors {
  const placed = noErrors(count);
  for (const { field, message } of errors) {
    const match = /^(items|holdings|candidates)\[(\d+)\]\.(\w+)$/.exec(field);
    const target = match && FIELD_OF[match[3]];
    const index = match ? Number(match[2]) : -1;
    if (target && index < count && !placed.lines[index][target])
      placed.lines[index][target] = message;
    else if (field === 'name' && !placed.name) placed.name = message;
    else if (field === listName && !placed.list) placed.list = message;
    else placed.rest.push(message);
  }
  return placed;
}

export function hasErrors(errors: FormErrors) {
  return (
    errors.name !== undefined ||
    errors.list !== undefined ||
    errors.rest.length > 0 ||
    errors.lines.some((line) => Object.values(line).some(Boolean))
  );
}

// The plan the recommendation screen hands over: `#/portfolios/plan?name=...&item=SYMBOL:WEIGHT&item=...`.
export function planPrefill(query: string): { name: string; lines: Line[] } | null {
  const params = new URLSearchParams(query);
  const lines: Line[] = [];
  for (const value of params.getAll('item')) {
    const [symbol, weight, extra] = value.split(':');
    if (
      extra !== undefined ||
      parseSymbol(symbol ?? null) === null ||
      !/^\d+(\.\d+)?$/.test(weight ?? '')
    ) {
      continue;
    }
    if (lines.length < MAX_ITEMS) lines.push({ ...emptyLine(lines.length), symbol, weight });
  }
  return lines.length === 0
    ? null
    : { name: (params.get('name') ?? '').slice(0, MAX_NAME_LENGTH), lines };
}

// Weights in hundredths of a percent that add up to exactly 100% in proportion to `weights` (each at least 0.01%), so a
// recommended composition, whose rounded shares may total 100.01% or leave out a cash share, can be saved as a plan.
export function planWeights(weights: readonly number[]): string[] {
  const total = weights.reduce((sum, weight) => sum + weight, 0);
  const exact = weights.map((weight) => (weight / total) * 10000);
  const units = exact.map((share) => Math.max(1, Math.floor(share)));
  let surplus = 10000 - units.reduce((sum, unit) => sum + unit, 0);
  const byRemainder = exact
    .map((share, index) => ({ index, rest: share - Math.floor(share) }))
    .sort((a, b) => b.rest - a.rest || a.index - b.index);
  for (let step = 0; surplus > 0; step++, surplus--)
    units[byRemainder[step % units.length].index]++;
  while (surplus < 0) {
    let largest = 0;
    units.forEach((unit, index) => {
      if (unit > units[largest]) largest = index;
    });
    units[largest]--;
    surplus++;
  }
  return units.map((unit) => plain(unit / 100));
}

// The address of the plan screen prefilled with a composition, or null when it has more assets than a plan can hold.
export function planPath(
  name: string,
  positions: readonly { symbol: string; weightPercent: number }[],
) {
  if (positions.length === 0 || positions.length > MAX_ITEMS) return null;
  const weights = planWeights(positions.map((position) => position.weightPercent));
  const items = positions
    .map((position, index) => `item=${position.symbol}:${weights[index]}`)
    .join('&');
  return `/portfolios/plan?name=${encodeURIComponent(name)}&${items}` as const;
}

export const MAX_CANDIDATES = 5;

// Candidates to add to the whole account: each a symbol and a weight, together below 100% so the holdings keep a share.
export function checkCandidates(lines: readonly Line[]) {
  const errors = noErrors(lines.length);
  const candidates: { symbol: string; weightPercent: number }[] = [];
  let hundredths = 0;
  if (lines.length === 0) errors.list = '후보 종목을 한 개 이상 입력해 주세요.';
  lines.forEach((line, index) => {
    const lineErrors = errors.lines[index];
    lineErrors.symbol = symbolMessage(lines, index);
    const weight = parseWeight(line.weight);
    if (typeof weight === 'string') lineErrors.weight = weight;
    else {
      hundredths += Math.round(weight * 100);
      candidates.push({ symbol: normalizeSymbol(line.symbol), weightPercent: weight });
    }
  });
  if (!errors.list && !errors.lines.some((line) => line.weight) && hundredths >= 10000) {
    errors.list = '편입 비중의 합계는 100% 미만이어야 합니다.';
  }
  const failed =
    errors.list !== undefined || errors.lines.some((line) => Object.values(line).some(Boolean));
  return { errors, candidates: failed ? null : candidates };
}
