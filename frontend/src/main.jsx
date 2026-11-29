import React, { useState } from 'react';
import { createRoot } from 'react-dom/client';
import './styles.css';

const percent = new Intl.NumberFormat('ko-KR', { style: 'percent', maximumFractionDigits: 2 });

function App() {
  const [result, setResult] = useState(null);
  const [loading, setLoading] = useState(false);
  const [failed, setFailed] = useState(false);

  async function runAnalysis() {
    setLoading(true);
    setFailed(false);
    setResult(null);
    try {
      const response = await fetch('/api/dev/analysis-demo', { cache: 'no-store' });
      if (!response.ok) {
        throw new Error('Analysis request failed');
      }
      setResult(await response.json());
    } catch {
      setFailed(true);
    } finally {
      setLoading(false);
    }
  }

  return (
    <main>
      <h1>QuantPilot 분석 예제</h1>
      <p>합성 가격 데이터의 누적 수익률과 최대 낙폭을 계산합니다.</p>
      <button type="button" onClick={runAnalysis} disabled={loading}>
        {loading ? '분석 중…' : '예제 분석 실행'}
      </button>
      {failed && <p role="alert">분석을 실행하지 못했습니다. 서비스 상태를 확인하고 다시 시도하세요.</p>}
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
    </main>
  );
}

createRoot(document.getElementById('root')).render(<App />);
