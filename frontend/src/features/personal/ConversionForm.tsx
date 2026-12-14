import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/index';
import { Field } from '../auth/Field';
import { LineInputs } from './LineInputs';
import {
  checkForm,
  emptyLine,
  hasErrors,
  noErrors,
  placeServerErrors,
  validateName,
  type FormErrors,
} from './portfolioModel';
import { convertPlan, type Portfolio } from './portfolioApi';

const GENERAL_FAILURE = '전환하지 못했습니다. 잠시 후 다시 시도해 주세요.';

// Turns a plan into actual holdings once the user has bought it: the real quantity and average price of every symbol.
export function ConversionForm({
  plan,
  onDone,
  onCancel,
}: {
  plan: Portfolio;
  onDone: (created: Portfolio) => void;
  onCancel: () => void;
}) {
  const { signedOut } = useAuth();
  const [name, setName] = useState('');
  const [lines, setLines] = useState(() =>
    plan.items.map((item, index) => ({ ...emptyLine(index), symbol: item.symbol })),
  );
  const [errors, setErrors] = useState<FormErrors>(noErrors(plan.items.length));
  const [notice, setNotice] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const pending = useRef<AbortController | null>(null);
  const newKey = useCallback(() => 0, []);
  const prefix = 'convert-' + plan.id;

  useEffect(() => () => pending.current?.abort(), []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setNotice('');
    const checked = checkForm('ACTUAL', null, lines);
    // The name is optional here: without one the server names the new portfolio after the plan.
    if (name.trim() !== '') checked.errors.name = validateName(name);
    setErrors(checked.errors);
    if (checked.items === null || checked.errors.name) return;

    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setSubmitting(true);
    try {
      const body =
        name.trim() === ''
          ? { holdings: checked.items }
          : { name: name.trim(), holdings: checked.items };
      const outcome = await convertPlan(plan.id, body, controller.signal);
      if (outcome.status === 'ok') onDone(outcome.data);
      else if (outcome.status === 'signedOut') signedOut();
      else if (outcome.status === 'rejected') {
        const placed = placeServerErrors(outcome.errors, lines.length, 'holdings');
        setErrors(placed);
        setNotice(hasErrors(placed) ? '' : outcome.message);
      } else setNotice(GENERAL_FAILURE);
    } catch {
      if (!controller.signal.aborted) setNotice(GENERAL_FAILURE);
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        setSubmitting(false);
      }
    }
  }

  return (
    <form
      className="auth-form conversion"
      aria-label={`${plan.name} 실제 투자로 전환`}
      onSubmit={(event) => void submit(event)}
      noValidate
    >
      <p>
        실제로 매수한 수량과 평균 매입가(USD)를 종목마다 입력하세요. 계획은 그대로 남고 새 실제
        투자가 만들어집니다.
      </p>
      <Field
        id={prefix + '-name'}
        label="새 포트폴리오 이름 (비우면 계획 이름 + (실제))"
        error={errors.name}
      >
        <input
          id={prefix + '-name'}
          type="text"
          maxLength={80}
          value={name}
          aria-invalid={errors.name ? true : undefined}
          onChange={(event) => setName(event.target.value)}
        />
      </Field>
      <LineInputs
        kind="ACTUAL"
        lines={lines}
        errors={errors}
        idPrefix={prefix}
        fixed
        onChange={(next) => {
          setLines(next);
          setErrors(noErrors(next.length));
        }}
        newKey={newKey}
      />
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
          {submitting ? '전환하는 중…' : '실제 투자로 전환'}
        </button>
        <button type="button" className="secondary-button" onClick={onCancel}>
          취소
        </button>
      </div>
    </form>
  );
}
