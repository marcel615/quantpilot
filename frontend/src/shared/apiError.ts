import { isArrayOf, isRecord, isString } from './json';

export type FieldError = { field: string; message: string };

// The one error body of every Spring API response: `code` is stable, `message` is user-safe.
export type ApiError = { code: string; message: string; errors: FieldError[] };

export function isFieldError(value: unknown): value is FieldError {
  return isRecord(value) && isString(value.field) && isString(value.message);
}

export function isApiError(value: unknown): value is ApiError {
  return (
    isRecord(value) &&
    isString(value.code) &&
    isString(value.message) &&
    isArrayOf(value.errors, isFieldError)
  );
}

// Returns undefined when the body is not the common JSON error, e.g. from a proxy or a stopped server.
export async function readApiError(response: Response): Promise<ApiError | undefined> {
  try {
    const payload: unknown = await response.json();
    return isApiError(payload) ? payload : undefined;
  } catch {
    return undefined;
  }
}
