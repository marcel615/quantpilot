import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';

import { AuthProvider } from '../auth/index';
import PortfolioForm from './PortfolioForm';
import PortfolioList from './PortfolioList';
import { apiError, stubApi } from './testApi';

const plan = {
  id: 'p-1',
  kind: 'PLAN',
  name: '성장 계획',
  convertedPortfolioId: null,
  createdAt: '2026-12-14T00:00:00Z',
  updatedAt: '2026-12-14T00:00:00Z',
  items: [
    { symbol: 'NVDA', targetWeightPercent: 60 },
    { symbol: 'SPY', targetWeightPercent: 40 },
  ],
};
const actual = {
  id: 'a-1',
  kind: 'ACTUAL',
  name: '연금 계좌',
  convertedPortfolioId: null,
  createdAt: '2026-12-14T00:00:00Z',
  updatedAt: '2026-12-14T00:00:00Z',
  items: [{ symbol: 'SPY', quantity: 10.5, averagePrice: 400.1234 }],
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  window.location.hash = '';
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
});

const inApp = (node: React.ReactNode) => render(<AuthProvider>{node}</AuthProvider>);

it('shows the empty lists with the way to start each', async () => {
  stubApi({ 'GET /api/portfolios': () => Response.json({ portfolios: [] }) });
  inApp(<PortfolioList />);

  expect(await screen.findByText('저장된 투자 계획이 없습니다.')).toBeTruthy();
  expect(screen.getByText('등록된 실제 보유 자산이 없습니다.')).toBeTruthy();
  expect(screen.getByRole('link', { name: '투자 계획 저장' }).getAttribute('href')).toBe(
    '#/portfolios/plan',
  );
  expect(screen.getByRole('link', { name: '보유 자산 등록' }).getAttribute('href')).toBe(
    '#/portfolios/holdings',
  );
});

it('lists plans and holdings apart and offers retry when loading fails', async () => {
  let failing = true;
  stubApi({
    'GET /api/portfolios': () =>
      failing
        ? apiError(503, 'ANALYSIS_UNAVAILABLE', '잠시 후 다시 시도해 주세요.')
        : Response.json({ portfolios: [plan, actual] }),
  });
  const user = userEvent.setup();
  inApp(<PortfolioList />);

  expect(await screen.findByRole('alert')).toBeTruthy();
  failing = false;
  await user.click(screen.getByRole('button', { name: '다시 시도' }));

  expect(await screen.findByText('NVDA 60%, SPY 40%')).toBeTruthy();
  expect(screen.getByText('SPY 10.5주')).toBeTruthy();
  expect(screen.getByRole('link', { name: '성장 계획 수정' }).getAttribute('href')).toBe(
    '#/portfolios/plan?id=p-1',
  );
  expect(screen.getByRole('link', { name: '연금 계좌 수정' }).getAttribute('href')).toBe(
    '#/portfolios/holdings?id=a-1',
  );
});

it('deletes only after a confirmation and keeps the portfolio when deleting fails', async () => {
  let deleteAnswer = () => new Response('', { status: 500 });
  const api = stubApi({
    'GET /api/portfolios': () => Response.json({ portfolios: [actual] }),
    'DELETE /api/portfolios/a-1': () => deleteAnswer(),
  });
  const user = userEvent.setup();
  inApp(<PortfolioList />);

  await user.click(await screen.findByRole('button', { name: '연금 계좌 삭제' }));
  expect(api.sent('DELETE /api/portfolios/a-1')).toHaveLength(0);
  await user.click(screen.getByRole('button', { name: '연금 계좌 삭제 확인' }));
  expect((await screen.findAllByRole('alert')).map((node) => node.textContent)).toContain(
    '삭제하지 못했습니다. 잠시 후 다시 시도해 주세요.',
  );
  expect(screen.getByText('SPY 10.5주')).toBeTruthy();

  deleteAnswer = () => new Response(null, { status: 204 });
  await user.click(screen.getByRole('button', { name: '연금 계좌 삭제 확인' }));
  expect(api.sent('DELETE /api/portfolios/a-1')).toHaveLength(2);
});

it('converts a plan into actual holdings with the real quantity and price', async () => {
  const converted = { ...actual, id: 'a-2', name: '성장 계획 (실제)' };
  const api = stubApi({
    'GET /api/portfolios': () => Response.json({ portfolios: [plan] }),
    'POST /api/portfolios/p-1/conversion': () => Response.json(converted, { status: 201 }),
  });
  const user = userEvent.setup();
  inApp(<PortfolioList />);

  await user.click(await screen.findByRole('button', { name: '성장 계획 실제 투자로 전환' }));
  const form = screen.getByRole('form', { name: '성장 계획 실제 투자로 전환' });
  await user.click(within(form).getByRole('button', { name: '실제 투자로 전환' }));
  expect(within(form).getAllByRole('alert')).toHaveLength(4);
  expect(api.sent('POST /api/portfolios/p-1/conversion')).toHaveLength(0);

  const [nvdaQuantity, nvdaPrice, spyQuantity, spyPrice] = within(form)
    .getAllByRole('textbox')
    .slice(1);
  await user.type(nvdaQuantity, '2');
  await user.type(nvdaPrice, '100');
  await user.type(spyQuantity, '1.5');
  await user.type(spyPrice, '400.5');
  await user.click(within(form).getByRole('button', { name: '실제 투자로 전환' }));

  expect(await screen.findByText(/「성장 계획 \(실제\)」 실제 투자를 만들었습니다/)).toBeTruthy();
  expect(api.sent('POST /api/portfolios/p-1/conversion')).toEqual([
    {
      holdings: [
        { symbol: 'NVDA', quantity: 2, averagePrice: 100 },
        { symbol: 'SPY', quantity: 1.5, averagePrice: 400.5 },
      ],
    },
  ]);
});

it('shows a refused conversion of a plan that was converted elsewhere', async () => {
  stubApi({
    'GET /api/portfolios': () => Response.json({ portfolios: [plan] }),
    'POST /api/portfolios/p-1/conversion': () =>
      apiError(409, 'PORTFOLIO_ALREADY_CONVERTED', '이미 실제 투자로 전환한 계획입니다.'),
  });
  const user = userEvent.setup();
  inApp(<PortfolioList />);

  await user.click(await screen.findByRole('button', { name: '성장 계획 실제 투자로 전환' }));
  const form = screen.getByRole('form', { name: '성장 계획 실제 투자로 전환' });
  const boxes = within(form).getAllByRole('textbox').slice(1);
  for (const box of boxes) await user.type(box, '1');
  await user.click(within(form).getByRole('button', { name: '실제 투자로 전환' }));

  expect(await within(form).findByText('이미 실제 투자로 전환한 계획입니다.')).toBeTruthy();
});

it('saves a plan, and sends nothing while the weights do not add up', async () => {
  const api = stubApi({
    'POST /api/portfolios': () => Response.json(plan, { status: 201 }),
  });
  const user = userEvent.setup();
  inApp(<PortfolioForm kind="PLAN" id={null} prefill={null} />);

  await user.type(await screen.findByLabelText('계획 이름 (40자 이내)'), '성장 계획');
  await user.type(screen.getByLabelText('종목 티커'), 'nvda');
  await user.type(screen.getByLabelText('목표 비중(%)'), '60');
  await user.click(screen.getByRole('button', { name: '저장' }));
  expect((await screen.findByText(/현재 60%입니다/)).textContent).toContain('100%');
  expect(api.sent('POST /api/portfolios')).toHaveLength(0);

  await user.click(screen.getByRole('button', { name: '종목 추가' }));
  const [, second] = screen.getAllByLabelText('종목 티커');
  await user.type(second, 'SPY');
  await user.type(screen.getAllByLabelText('목표 비중(%)')[1], '40');
  await user.click(screen.getByRole('button', { name: '저장' }));

  await vi.waitFor(() => expect(window.location.hash).toBe('#/portfolios'));
  expect(api.sent('POST /api/portfolios')).toEqual([
    {
      kind: 'PLAN',
      name: '성장 계획',
      items: [
        { symbol: 'NVDA', targetWeightPercent: 60 },
        { symbol: 'SPY', targetWeightPercent: 40 },
      ],
    },
  ]);
});

it('shows the server refusal of a taken name and of an unsupported symbol under their inputs', async () => {
  const answers = [
    () => apiError(409, 'PORTFOLIO_NAME_TAKEN', '같은 이름의 포트폴리오가 이미 있습니다.'),
    () =>
      apiError(400, 'REQUEST_INVALID', '입력값을 확인해 주세요.', [
        { field: 'items[0].symbol', message: '지원하지 않는 종목입니다.' },
      ]),
  ];
  stubApi({ 'POST /api/portfolios': () => (answers.shift() ?? answers[0])() });
  const user = userEvent.setup();
  inApp(
    <PortfolioForm
      kind="PLAN"
      id={null}
      prefill={{
        name: '성장',
        lines: [{ key: 0, symbol: 'ZZZZ', weight: '100', quantity: '', price: '' }],
      }}
    />,
  );

  await user.click(await screen.findByRole('button', { name: '저장' }));
  expect(await screen.findByText('같은 이름의 포트폴리오가 이미 있습니다.')).toBeTruthy();
  await user.click(screen.getByRole('button', { name: '저장' }));
  expect(await screen.findByText('지원하지 않는 종목입니다.')).toBeTruthy();
  expect(window.location.hash).toBe('');
});

it('edits a saved portfolio with its stored values and updates it', async () => {
  const api = stubApi({
    'GET /api/portfolios/a-1': () => Response.json(actual),
    'PUT /api/portfolios/a-1': () => Response.json(actual),
  });
  const user = userEvent.setup();
  inApp(<PortfolioForm kind="ACTUAL" id="a-1" prefill={null} />);

  const quantity = await screen.findByLabelText('보유 수량');
  expect((quantity as HTMLInputElement).value).toBe('10.5');
  expect((screen.getByLabelText('평균 매입가(USD)') as HTMLInputElement).value).toBe('400.1234');
  await user.clear(quantity);
  await user.type(quantity, '12');
  await user.click(screen.getByRole('button', { name: '저장' }));

  await vi.waitFor(() => expect(api.sent('PUT /api/portfolios/a-1')).toHaveLength(1));
  expect(api.sent('PUT /api/portfolios/a-1')[0]).toEqual({
    name: '연금 계좌',
    items: [{ symbol: 'SPY', quantity: 12, averagePrice: 400.1234 }],
    reason: 'TRADE',
  });
});

it('sends why and what for when holdings change, and the reason handed over by rebalancing', async () => {
  const api = stubApi({
    'GET /api/portfolios/a-1': () => Response.json(actual),
    'PUT /api/portfolios/a-1': () => Response.json(actual),
  });
  const user = userEvent.setup();
  inApp(<PortfolioForm kind="ACTUAL" id="a-1" prefill={null} reason="REBALANCING" />);

  const reason = (await screen.findByLabelText('변경 사유')) as HTMLSelectElement;
  expect(reason.value).toBe('REBALANCING');
  await user.selectOptions(reason, 'CORRECTION');
  await user.type(screen.getByLabelText(/변경 메모/), '  수량 오타  ');
  await user.click(screen.getByRole('button', { name: '저장' }));

  await vi.waitFor(() => expect(api.sent('PUT /api/portfolios/a-1')).toHaveLength(1));
  expect(api.sent('PUT /api/portfolios/a-1')[0]).toEqual({
    name: '연금 계좌',
    items: [{ symbol: 'SPY', quantity: 10.5, averagePrice: 400.1234 }],
    reason: 'CORRECTION',
    memo: '수량 오타',
  });
});

it('offers a memo but no reason when a plan is edited and none for a new portfolio', async () => {
  const api = stubApi({
    'GET /api/portfolios/p-1': () => Response.json(plan),
    'PUT /api/portfolios/p-1': () => Response.json(plan),
  });
  const user = userEvent.setup();
  const edit = inApp(<PortfolioForm kind="PLAN" id="p-1" prefill={null} />);

  await screen.findByLabelText(/변경 메모/);
  expect(screen.queryByLabelText('변경 사유')).toBeNull();
  await user.click(screen.getByRole('button', { name: '저장' }));
  await vi.waitFor(() => expect(api.sent('PUT /api/portfolios/p-1')).toHaveLength(1));
  expect(api.sent('PUT /api/portfolios/p-1')[0]).not.toHaveProperty('reason');
  edit.unmount();

  inApp(<PortfolioForm kind="ACTUAL" id={null} prefill={null} />);
  expect(screen.queryByLabelText(/변경 메모/)).toBeNull();
});

it('says so when the portfolio to edit is gone or of another kind', async () => {
  stubApi({
    'GET /api/portfolios/gone': () =>
      apiError(404, 'PORTFOLIO_NOT_FOUND', '포트폴리오를 찾을 수 없습니다.'),
    'GET /api/portfolios/p-1': () => Response.json(plan),
  });
  const gone = inApp(<PortfolioForm kind="PLAN" id="gone" prefill={null} />);
  expect(await screen.findByText('포트폴리오를 찾을 수 없습니다.')).toBeTruthy();
  gone.unmount();

  inApp(<PortfolioForm kind="ACTUAL" id="p-1" prefill={null} />);
  expect(await screen.findByText('종류가 맞지 않는 포트폴리오입니다')).toBeTruthy();
});
