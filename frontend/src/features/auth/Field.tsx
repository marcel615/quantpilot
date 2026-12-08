import type { ReactNode } from 'react';

// A labelled input with its validation message, which the input names in aria-describedby.
export function Field({
  id,
  label,
  error,
  children,
}: {
  id: string;
  label: string;
  error?: string;
  children: ReactNode;
}) {
  return (
    <div className="auth-field">
      <label htmlFor={id}>{label}</label>
      {children}
      {error && (
        <p id={id + '-error'} role="alert" className="field-error">
          {error}
        </p>
      )}
    </div>
  );
}
