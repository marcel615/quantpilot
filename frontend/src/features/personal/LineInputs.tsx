import { MAX_ITEMS, type FormErrors, type Line, type LineField } from './portfolioModel';

type Props = {
  kind: 'PLAN' | 'ACTUAL';
  lines: Line[];
  errors: FormErrors;
  idPrefix: string;
  // A fixed list (the symbols of a plan being converted) cannot gain or lose lines.
  fixed?: boolean;
  weightLabel?: string;
  maxLines?: number;
  onChange: (lines: Line[]) => void;
  newKey: () => number;
};

// The editable lines of a plan (symbol and weight) or of holdings (symbol, quantity and average price).
export function LineInputs({
  kind,
  lines,
  errors,
  idPrefix,
  fixed = false,
  weightLabel = '목표 비중(%)',
  maxLines = MAX_ITEMS,
  onChange,
  newKey,
}: Props) {
  function edit(index: number, field: LineField, value: string) {
    onChange(lines.map((line, at) => (at === index ? { ...line, [field]: value } : line)));
  }
  const columns: Array<{ field: LineField; label: string }> =
    kind === 'PLAN'
      ? [{ field: 'weight', label: weightLabel }]
      : [
          { field: 'quantity', label: '보유 수량' },
          { field: 'price', label: '평균 매입가(USD)' },
        ];
  return (
    <div className="scenario-rows">
      {lines.map((line, index) => {
        const lineErrors = errors.lines[index] ?? {};
        const fields: Array<{ field: LineField; label: string }> = [
          ...(fixed ? [] : [{ field: 'symbol' as const, label: '종목 티커' }]),
          ...columns,
        ];
        return (
          <div
            className="scenario-row"
            role="group"
            aria-label={`${index + 1}번째 종목`}
            key={line.key}
          >
            {fixed && <span className="scenario-symbol">{line.symbol}</span>}
            {fields.map(({ field, label }) => {
              const id = `${idPrefix}-${line.key}-${field}`;
              const error = lineErrors[field];
              return (
                <div className="line-field" key={field}>
                  <label htmlFor={id}>{label}</label>
                  <input
                    id={id}
                    type="text"
                    inputMode={field === 'symbol' ? 'text' : 'decimal'}
                    autoComplete="off"
                    maxLength={field === 'symbol' ? 17 : 24}
                    value={line[field]}
                    aria-invalid={error ? true : undefined}
                    aria-describedby={error ? id + '-error' : undefined}
                    onChange={(event) => edit(index, field, event.target.value)}
                  />
                  {error && (
                    <span id={id + '-error'} role="alert" className="field-error">
                      {error}
                    </span>
                  )}
                </div>
              );
            })}
            {!fixed && (
              <button
                type="button"
                className="secondary-button"
                onClick={() => onChange(lines.filter((_, at) => at !== index))}
              >
                {index + 1}번째 종목 삭제
              </button>
            )}
          </div>
        );
      })}
      {!fixed && lines.length < maxLines && (
        <div>
          <button
            type="button"
            className="secondary-button"
            onClick={() =>
              onChange([
                ...lines,
                { key: newKey(), symbol: '', weight: '', quantity: '', price: '' },
              ])
            }
          >
            종목 추가
          </button>
        </div>
      )}
    </div>
  );
}
