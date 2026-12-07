import { useState } from 'react';
import { readApiError } from '../../shared/apiError';
import { isFiniteNumber, isRecord } from '../../shared/json';

type AnalysisDemoResult = {
  cumulativeReturn: number;
  maximumDrawdown: number;
};

const FAILURE_MESSAGE = '분석을 실행하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.';

const percent = new Intl.NumberFormat('ko-KR', { style: 'percent', maximumFractionDigits: 2 });

export default function AnalysisDemo() {
  const [result, setResult] = useState<AnalysisDemoResult | null>(null);
  const [loading, setLoading] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);

  async function runAnalysis() {
    setLoading(true);
    setFailure(null);
    setResult(null);
    try {
      const response = await fetch('/api/dev/analysis-demo', { cache: 'no-store' });
      if (!response.ok) {
        const error = await readApiError(response);
        setFailure(error?.message ?? FAILURE_MESSAGE);
        return;
      }
      const analysis: unknown = await response.json();
      if (
        !isRecord(analysis) ||
        !isFiniteNumber(analysis.cumulativeReturn) ||
        !isFiniteNumber(analysis.maximumDrawdown)
      ) {
        throw new Error('Invalid analysis response');
      }
      setResult({
        cumulativeReturn: analysis.cumulativeReturn,
        maximumDrawdown: analysis.maximumDrawdown,
      });
    } catch {
      setFailure(FAILURE_MESSAGE);
    } finally {
      setLoading(false);
    }
  }

  return (
    <section className="panel" aria-label="합성 분석 실행">
      <p>합성 가격 데이터의 누적 수익률과 최대 낙폭을 계산합니다.</p>
      <button type="button" onClick={runAnalysis} disabled={loading}>
        {loading ? '분석 중…' : '예제 분석 실행'}
      </button>
      {failure && <p role="alert">{failure}</p>}
      <div aria-live="polite">
        {result && (
          <dl>
            <div>
              <dt>누적 수익률</dt>
              <dd>{percent.format(result.cumulativeReturn)}</dd>
            </div>
            <div>
              <dt>최대 낙폭</dt>
              <dd>{percent.format(result.maximumDrawdown)}</dd>
            </div>
          </dl>
        )}
      </div>
    </section>
  );
}
