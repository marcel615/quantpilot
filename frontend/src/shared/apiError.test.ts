import { expect, it } from 'vitest';

import { isApiError, readApiError } from './apiError';

const error = { code: 'MARKET_CATALOG_UNAVAILABLE', message: '불러오지 못했습니다.', errors: [] };

it('accepts only the common error body', () => {
  expect(isApiError(error)).toBe(true);
  expect(
    isApiError({ ...error, errors: [{ field: 'symbols', message: '종목을 확인하세요.' }] }),
  ).toBe(true);
  expect(isApiError({ errors: [] })).toBe(false);
  expect(isApiError({ ...error, errors: [{ field: 'symbols' }] })).toBe(false);
  expect(isApiError({ ...error, code: 503 })).toBe(false);
  expect(isApiError(null)).toBe(false);
});

it('reads the error of a failed response and tolerates any other body', async () => {
  expect(await readApiError(Response.json(error, { status: 503 }))).toEqual(error);
  expect(await readApiError(new Response('<html>Bad Gateway</html>', { status: 502 }))).toBe(
    undefined,
  );
  expect(await readApiError(new Response(null, { status: 503 }))).toBe(undefined);
  expect(await readApiError(Response.json({ timestamp: 1, status: 400 }, { status: 400 }))).toBe(
    undefined,
  );
});
