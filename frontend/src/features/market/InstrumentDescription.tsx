import type { Instrument } from './types';

export function InstrumentDescription({ instrument }: { instrument: Instrument }) {
  return (
    <>
      <strong>{instrument.symbol}</strong> <span>{instrument.name}</span>
      <span className="instrument-category">
        {[
          instrument.type === 'STOCK' ? '주식' : 'ETF',
          instrument.exchange,
          instrument.classification,
        ]
          .filter(Boolean)
          .join(' · ')}
      </span>
    </>
  );
}
