import { expect, it } from 'vitest';

import {
  checkCandidates,
  checkForm,
  emptyLine,
  placeServerErrors,
  planPath,
  planWeights,
  plain,
  parseQuantity,
  planPrefill,
  type Line,
} from './portfolioModel';

const plan = (...pairs: [string, string][]): Line[] =>
  pairs.map(([symbol, weight], key) => ({ ...emptyLine(key), symbol, weight }));
const holdings = (...rows: [string, string, string][]): Line[] =>
  rows.map(([symbol, quantity, price], key) => ({ ...emptyLine(key), symbol, quantity, price }));

it('accepts a plan whose weights add up to 100 and normalizes the symbols', () => {
  const { items, errors } = checkForm('PLAN', ' 성장 ', plan([' nvda ', '60.5'], ['SPY', '39.5']));

  expect(errors.list).toBeUndefined();
  expect(items).toEqual([
    { symbol: 'NVDA', targetWeightPercent: 60.5 },
    { symbol: 'SPY', targetWeightPercent: 39.5 },
  ]);
});

it('adds the weights exactly, so 33.33 + 33.33 + 33.34 is 100', () => {
  const { items } = checkForm('PLAN', '계획', plan(['A', '33.33'], ['B', '33.33'], ['C', '33.34']));

  expect(items).not.toBeNull();
});

it('reports every mistake of a plan at once', () => {
  const { items, errors } = checkForm(
    'PLAN',
    ' ',
    plan(['NVDA', '60'], ['NVDA', '33.333'], ['', '10'], ['spy!', 'x']),
  );

  expect(items).toBeNull();
  expect(errors.name).toBe('이름을 입력해 주세요.');
  expect(errors.lines[1].symbol).toBe('이미 입력한 종목입니다.');
  expect(errors.lines[1].weight).toContain('소수점 2자리');
  expect(errors.lines[2].symbol).toBe('종목 티커를 입력해 주세요.');
  expect(errors.lines[3].symbol).toBe('올바른 티커를 입력해 주세요.');
  expect(errors.lines[3].weight).toContain('숫자');
});

it('says what the weights add up to when they miss 100', () => {
  const { items, errors } = checkForm('PLAN', '계획', plan(['NVDA', '60'], ['SPY', '30']));

  expect(items).toBeNull();
  expect(errors.list).toBe('목표 비중의 합계는 100%여야 합니다. 현재 90%입니다.');
});

it('checks the quantity and the average price of holdings', () => {
  expect(checkForm('ACTUAL', '계좌', holdings(['NVDA', '10.5', '120.1234'])).items).toEqual([
    { symbol: 'NVDA', quantity: 10.5, averagePrice: 120.1234 },
  ]);

  const { items, errors } = checkForm(
    'ACTUAL',
    '계좌',
    holdings(['NVDA', '0', '1'], ['SPY', '1.123456789', '1.12345'], ['AAPL', '', '-1']),
  );
  expect(items).toBeNull();
  expect(errors.lines[0].quantity).toContain('0보다 커야');
  expect(errors.lines[1].quantity).toContain('소수점 8자리');
  expect(errors.lines[1].price).toContain('소수점 4자리');
  expect(errors.lines[2].quantity).toBe('값을 입력해 주세요.');
  expect(errors.lines[2].price).toContain('숫자');
});

it('rejects an empty list and too long a name', () => {
  expect(checkForm('ACTUAL', '가'.repeat(41), []).errors.name).toContain('40자');
  expect(checkForm('ACTUAL', '계좌', []).errors.list).toBe('종목을 한 개 이상 입력해 주세요.');
});

it('keeps candidates below 100% in total', () => {
  expect(checkCandidates(plan(['BLNK', '10'], ['SPY', '5.5'])).candidates).toEqual([
    { symbol: 'BLNK', weightPercent: 10 },
    { symbol: 'SPY', weightPercent: 5.5 },
  ]);
  expect(checkCandidates(plan(['BLNK', '60'], ['SPY', '40'])).errors.list).toBe(
    '편입 비중의 합계는 100% 미만이어야 합니다.',
  );
  expect(checkCandidates([]).errors.list).toContain('한 개 이상');
});

it('puts the server errors under the inputs they name', () => {
  const placed = placeServerErrors(
    [
      { field: 'name', message: '이름이 중복입니다.' },
      { field: 'items[1].targetWeightPercent', message: '비중이 너무 큽니다.' },
      { field: 'holdings[0].quantity', message: '수량 오류' },
      { field: 'items', message: '합계 오류' },
      { field: 'items[9].symbol', message: '범위 밖' },
      { field: 'other', message: '기타' },
    ],
    2,
    'items',
  );

  expect(placed.name).toBe('이름이 중복입니다.');
  expect(placed.lines[1].weight).toBe('비중이 너무 큽니다.');
  expect(placed.lines[0].quantity).toBe('수량 오류');
  expect(placed.list).toBe('합계 오류');
  expect(placed.rest).toEqual(['범위 밖', '기타']);
});

it('hands a recommendation over as an address and reads it back', () => {
  const path = planPath('균형형 QQQ 10%', [
    { symbol: 'QQQ', weightPercent: 10 },
    { symbol: 'SPY', weightPercent: 90.004 },
  ]);

  expect(path).toBe(
    '/portfolios/plan?name=%EA%B7%A0%ED%98%95%ED%98%95%20QQQ%2010%25&item=QQQ:10&item=SPY:90',
  );
  const prefill = planPrefill(path!.split('?')[1]);
  expect(prefill?.name).toBe('균형형 QQQ 10%');
  expect(prefill?.lines.map((line) => [line.symbol, line.weight])).toEqual([
    ['QQQ', '10'],
    ['SPY', '90'],
  ]);
});

it('ignores malformed items of an address', () => {
  expect(planPrefill('item=bad!:10&item=SPY:x&item=SPY:1:2')).toBeNull();
  expect(planPrefill('')).toBeNull();
  expect(planPrefill('item=SPY:100&item=nope')?.lines).toHaveLength(1);
});

it('turns a composition whose rounded shares miss 100% into a plan that totals exactly 100%', () => {
  // 33.34 + 33.33 + 33.33 plus the 10% candidate, each scaled by 0.9, rounds to 100.01% when typed back.
  const rounded = planWeights([30.01, 30, 30, 10]);
  expect(rounded.map(Number).map(Math.round)).toEqual([30, 30, 30, 10]);
  const hundredths = (weights: string[]) =>
    weights.reduce((sum, weight) => sum + Math.round(Number(weight) * 100), 0);
  expect(hundredths(rounded)).toBe(10000);
  // A cash share left out of the positions is spread in proportion.
  expect(planWeights([45, 45])).toEqual(['50', '50']);
  expect(hundredths(planWeights([33.34, 33.33, 33.33]))).toBe(10000);
  expect(hundredths(planWeights([99.99, 0.004]))).toBe(10000);
});

it('refuses a composition a plan cannot hold', () => {
  const many = Array.from({ length: 41 }, (_, index) => ({
    symbol: `S${index}`,
    weightPercent: 1,
  }));
  expect(planPath('n', many)).toBeNull();
  expect(planPath('n', many.slice(0, 40))).not.toBeNull();
});

it('keeps only the digits a number holds exactly and writes small values plainly', () => {
  expect(parseQuantity('1000000000.00000001')).toBe('유효숫자는 15자리까지 입력할 수 있습니다.');
  expect(parseQuantity('999999999999')).toBe(999999999999);
  expect(parseQuantity('0.00000001')).toBe(0.00000001);
  expect(plain(0.00000001)).toBe('0.00000001');
  expect(plain(2.5)).toBe('2.5');
  expect(plain(100)).toBe('100');
  // What was saved comes back as typed, so editing only the name sends the same quantity and price again.
  for (const typed of ['999999999998.123', '999999999.1234', '0.00000015', '1000000.12345678']) {
    expect(plain(Number(typed))).toBe(typed);
    expect(typeof parseQuantity(plain(Number(typed)))).toBe('number');
  }
});
