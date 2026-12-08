import type { FieldError } from '../../shared/apiError';

// Splits the server's field errors into the ones a form shows under its inputs and the rest for a general notice.
export function splitFieldErrors<K extends string>(
  errors: FieldError[],
  names: readonly K[],
): { fields: Partial<Record<K, string>>; rest: string[] } {
  const fields: Partial<Record<K, string>> = {};
  const rest: string[] = [];
  for (const { field, message } of errors) {
    const known = names.find((name) => name === field);
    if (known && fields[known] === undefined) fields[known] = message;
    else rest.push(message);
  }
  return { fields, rest };
}
