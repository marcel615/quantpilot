export const exampleSymbols = {
  NVDA: 'NVIDIA · 미국 주식',
  SPY: 'SPDR S&P 500 ETF Trust · 미국 ETF',
} as const;

export type ExampleSymbol = keyof typeof exampleSymbols;
export type SymbolProps = {
  symbol: ExampleSymbol | null;
  selectedSymbols: readonly ExampleSymbol[];
};

function isExampleSymbol(value: string): value is ExampleSymbol {
  return Object.hasOwn(exampleSymbols, value);
}

export function parseExampleSymbol(value: string | null): ExampleSymbol | null {
  return value !== null && isExampleSymbol(value) ? value : null;
}
