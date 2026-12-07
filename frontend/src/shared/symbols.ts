export const MAX_ANALYSIS_SYMBOLS = 40;
export type InstrumentSymbol = string;

const symbolPattern = /^[A-Z0-9]{1,12}(?:[.-][A-Z0-9]{1,4})?$/;

export function parseSymbol(value: string | null): InstrumentSymbol | null {
  return value !== null && symbolPattern.test(value) ? value : null;
}
