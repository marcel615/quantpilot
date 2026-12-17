import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useAuth } from '../auth/index';
import { Field } from '../auth/Field';
import { LineInputs } from './LineInputs';
import {
  checkForm,
  emptyLine,
  hasErrors,
  noErrors,
  placeServerErrors,
  plain,
  type FormErrors,
  type Line,
} from './portfolioModel';
import {
  createPortfolio,
  getPortfolio,
  updatePortfolio,
  type Portfolio,
  type PortfolioKind,
} from './portfolioApi';
import { CHOOSABLE_REASONS, REASONS, type ChoosableReason } from './historyApi';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';

const GENERAL_FAILURE = '저장하지 못했습니다. 잠시 후 다시 시도해 주세요.';

const COPY = {
  PLAN: {
    title: '투자 계획 저장',
    editTitle: '투자 계획 수정',
    lead: '목표 비중만 저장합니다. 계획은 실제 보유 자산으로 합산되지 않으며, 실제로 매수한 뒤 수량과 가격을 입력해 실제 투자로 전환할 수 있습니다.',
    nameLabel: '계획 이름',
  },
  ACTUAL: {
    title: '실제 보유 자산 등록',
    editTitle: '실제 보유 자산 수정',
    lead: '직접 보유한 종목의 수량과 평균 매입가(USD)를 입력합니다. 증권사 계좌와는 연동되지 않습니다.',
    nameLabel: '포트폴리오 이름',
  },
} as const;

type Initial = { name: string; lines: Line[] };

function linesOf(portfolio: Portfolio, kind: PortfolioKind): Line[] {
  return portfolio.items.map((item, index) => ({
    ...emptyLine(index),
    symbol: item.symbol,
    weight: kind === 'PLAN' ? String(item.targetWeightPercent ?? '') : '',
    quantity: kind === 'ACTUAL' ? (item.quantity === undefined ? '' : plain(item.quantity)) : '',
    price:
      kind === 'ACTUAL' ? (item.averagePrice === undefined ? '' : plain(item.averagePrice)) : '',
  }));
}

type Props = {
  kind: PortfolioKind;
  id: string | null;
  prefill: Initial | null;
  reason?: ChoosableReason;
};

const MAX_MEMO_LENGTH = 100;

// Creates a plan or a set of actual holdings, or edits the one named by `id`.
export default function PortfolioForm({ kind, id, prefill, reason }: Props) {
  const copy = COPY[kind];
  return (
    <RequireLogin title={id ? copy.editTitle : copy.title}>
      {id ? (
        <EditLoader kind={kind} id={id} reason={reason} />
      ) : (
        <Editor kind={kind} id={null} initial={prefill ?? blank()} />
      )}
    </RequireLogin>
  );
}

function blank(): Initial {
  return { name: '', lines: [emptyLine(0)] };
}

function EditLoader({
  kind,
  id,
  reason,
}: {
  kind: PortfolioKind;
  id: string;
  reason: ChoosableReason | undefined;
}) {
  const copy = COPY[kind];
  const load = useCallback((signal: AbortSignal) => getPortfolio(id, signal), [id]);
  const { state, reload } = useResource(load);
  if (state.status === 'loading') {
    return (
      <Card title={copy.editTitle}>
        <p role="status">저장된 내용을 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (state.status === 'rejected') {
    return (
      <Card title="포트폴리오를 찾을 수 없습니다">
        <p role="alert">{state.message}</p>
        <Action to="/portfolios">내 포트폴리오로 돌아가기</Action>
      </Card>
    );
  }
  if (state.status === 'failed') {
    return (
      <Card title={copy.editTitle}>
        <p role="alert">저장된 내용을 불러오지 못했습니다.</p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  const portfolio = state.data;
  if (portfolio.kind !== kind) {
    return (
      <Card title="종류가 맞지 않는 포트폴리오입니다">
        <p role="alert">
          {portfolio.kind === 'PLAN' ? '투자 계획' : '실제 투자'}는 이 화면에서 수정할 수 없습니다.
        </p>
        <Action to="/portfolios">내 포트폴리오로 돌아가기</Action>
      </Card>
    );
  }
  return (
    <Editor
      kind={kind}
      id={id}
      initial={{ name: portfolio.name, lines: linesOf(portfolio, kind) }}
      reason={reason}
    />
  );
}

function Editor({
  kind,
  id,
  initial,
  reason: initialReason,
}: {
  kind: PortfolioKind;
  id: string | null;
  initial: Initial;
  reason?: ChoosableReason;
}) {
  const copy = COPY[kind];
  const { signedOut } = useAuth();
  const [name, setName] = useState(initial.name);
  const [lines, setLines] = useState(initial.lines);
  const [errors, setErrors] = useState<FormErrors>(noErrors(initial.lines.length));
  const [notice, setNotice] = useState('');
  const [reason, setReason] = useState<ChoosableReason>(
    initialReason ?? (kind === 'ACTUAL' ? 'TRADE' : 'EDITED'),
  );
  const [memo, setMemo] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const nextKey = useRef(initial.lines.length);
  const pending = useRef<AbortController | null>(null);
  const newKey = useCallback(() => nextKey.current++, []);

  useEffect(() => () => pending.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setNotice('');
    const checked = checkForm(kind, name, lines);
    setErrors(checked.errors);
    if (checked.items === null) return;
    if ([...memo.trim()].length > MAX_MEMO_LENGTH) {
      setNotice(`변경 메모는 ${MAX_MEMO_LENGTH}자 이내로 입력해 주세요.`);
      return;
    }

    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setSubmitting(true);
    try {
      const body = { name: name.trim(), items: checked.items };
      const outcome = id
        ? await updatePortfolio(
            id,
            {
              ...body,
              ...(kind === 'ACTUAL' ? { reason } : {}),
              ...(memo.trim() ? { memo: memo.trim() } : {}),
            },
            controller.signal,
          )
        : await createPortfolio({ kind, ...body }, controller.signal);
      if (outcome.status === 'ok') {
        window.location.hash = '#/portfolios';
      } else if (outcome.status === 'signedOut') {
        signedOut();
      } else if (outcome.status === 'rejected') {
        const placed = placeServerErrors(outcome.errors, lines.length, 'items');
        setErrors(placed);
        setNotice(hasErrors(placed) ? '' : outcome.message);
      } else {
        setNotice(GENERAL_FAILURE);
      }
    } catch {
      if (!controller.signal.aborted) setNotice(GENERAL_FAILURE);
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setSubmitting(false);
      }
    }
  }

  const total =
    kind === 'PLAN' ? lines.reduce((sum, line) => sum + (Number(line.weight) || 0), 0) : null;
  return (
    <Card title={id ? copy.editTitle : copy.title}>
      <p>{copy.lead}</p>
      <form className="auth-form" onSubmit={(event) => void submit(event)} noValidate>
        <Field id="portfolio-name" label={`${copy.nameLabel} (40자 이내)`} error={errors.name}>
          <input
            id="portfolio-name"
            type="text"
            maxLength={80}
            value={name}
            aria-invalid={errors.name ? true : undefined}
            aria-describedby={errors.name ? 'portfolio-name-error' : undefined}
            onChange={(event) => setName(event.target.value)}
          />
        </Field>
        <LineInputs
          kind={kind}
          lines={lines}
          errors={errors}
          idPrefix="line"
          onChange={(next) => {
            setLines(next);
            setErrors(noErrors(next.length));
          }}
          newKey={newKey}
        />
        {id && (
          <>
            {kind === 'ACTUAL' && (
              <label>
                변경 사유
                <select
                  value={reason}
                  onChange={(event) => setReason(event.target.value as ChoosableReason)}
                >
                  {CHOOSABLE_REASONS.map((value) => (
                    <option key={value} value={value}>
                      {REASONS[value]}
                    </option>
                  ))}
                </select>
              </label>
            )}
            <Field
              id="portfolio-memo"
              label={`변경 메모 (선택, ${MAX_MEMO_LENGTH}자 이내)`}
              error={undefined}
            >
              <input
                id="portfolio-memo"
                type="text"
                value={memo}
                onChange={(event) => setMemo(event.target.value)}
              />
            </Field>
            <p className="market-note">
              저장하면 이전 구성과 이 변경이 변경 이력에 남습니다. 내용이 그대로이면 이력을 만들지
              않습니다.
            </p>
          </>
        )}
        {total !== null && (
          <p role="status">
            목표 비중 합계 {Math.round(total * 100) / 100}% (100%여야 저장할 수 있습니다)
          </p>
        )}
        {errors.list && (
          <p role="alert" className="field-error">
            {errors.list}
          </p>
        )}
        {errors.rest.map((message) => (
          <p role="alert" className="field-error" key={message}>
            {message}
          </p>
        ))}
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        <div className="actions">
          <button type="submit" disabled={submitting}>
            {submitting ? '저장하는 중…' : '저장'}
          </button>
          <Action to="/portfolios">취소</Action>
        </div>
      </form>
    </Card>
  );
}
