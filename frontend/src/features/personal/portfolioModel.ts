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

// A decimal typed with a point, at most `places` places and within (0, max]; the number or the message shown under
// the input (which its label already names).
function decimal(text: string, places: number, max: number): number | string {
  const value = text.trim();
  if (value === '') return '값을 입력해 주세요.';
  if (!/^\d+(\.\d+)?$/.test(value)) return '숫자로 입력해 주세요.';
  const fraction = value.split('.')[1] ?? '';
  if (fraction.length > places) return `소수점 ${places}자리까지 입력할 수 있습니다.`;
  const number = Number(value);
  if (number <= 0) return '0보다 커야 합니다.';
  if (number > max) return '값이 너무 큽니다.';
  return number;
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

export function planPath(
  name: string,
  positions: readonly { symbol: string; weightPercent: number }[],
) {
  const items = positions
    .map((position) => `item=${position.symbol}:${Math.round(position.weightPercent * 100) / 100}`)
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
