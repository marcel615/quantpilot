import { useEffect, useRef, useState } from 'react';

const marketIndices = ['FRED:NDQ100', 'FRED:NDQCOM', 'NYSE:NYA', 'FRED:VIXCLS'] as const;
const symbolPattern = /^[A-Z]+:[A-Z0-9.]{1,18}$/;

export function TradingView({ symbol, title }: { symbol?: string; title: string }) {
  const frame = useRef<HTMLIFrameElement>(null);
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    function onStatus(event: MessageEvent) {
      if (
        frame.current &&
        event.source === frame.current.contentWindow &&
        event.data === 'qp-widget-unavailable'
      ) {
        setFailed(true);
      }
    }
    window.addEventListener('message', onStatus);
    return () => window.removeEventListener('message', onStatus);
  }, []);

  if (symbol && !symbolPattern.test(symbol)) {
    return <p role="status">이 종목은 TradingView 위젯에서 지원되지 않습니다.</p>;
  }

  const script = symbol ? 'advanced-chart' : 'symbol-overview';
  const settings = symbol
    ? {
        symbol,
        interval: 'D',
        range: '3M',
        timezone: 'America/New_York',
        style: '1',
        allow_symbol_change: false,
        hide_side_toolbar: true,
        hide_volume: false,
        withdateranges: true,
      }
    : {
        symbols: marketIndices.map((index) => [index + '|1D']),
        changeMode: 'price-and-percent',
        dateRanges: ['1m|1D', '3m|1D', '12m|1D', '60m|1W', 'all|1M'],
        hideMarketStatus: true,
        showVolume: false,
      };
  const config = JSON.stringify({
    ...settings,
    autosize: true,
    width: '100%',
    height: '100%',
    colorTheme: 'light',
    theme: 'light',
    locale: 'kr',
  }).replaceAll('<', '\\u003c');
  const tradingViewUrl = symbol
    ? 'https://www.tradingview.com/symbols/' + symbol.replace(':', '-') + '/'
    : 'https://www.tradingview.com/markets/indices/quotes-us/';
  // A data document keeps the vendor bootstrap separate from the app origin.
  const embedHtml = `<!doctype html><html lang="ko">
    <meta charset="utf-8"><style>
      html,body{height:100%;margin:0;font:13px system-ui}
      .tradingview-widget-container{height:100%;overflow:hidden}
      .tradingview-widget-container__widget{height:calc(100% - 23px)}
      .tradingview-widget-copyright{text-align:center;line-height:23px}
    </style>
    <div class="tradingview-widget-container">
      <div class="tradingview-widget-container__widget"></div>
      <div class="tradingview-widget-copyright">
        <a href="${tradingViewUrl}" target="_blank" rel="noopener nofollow">TradingView에서 보기</a>
      </div>
      <script src="https://s3.tradingview.com/external-embedding/embed-widget-${script}.js" async
        onerror="parent.postMessage('qp-widget-unavailable','*')">${config}</script>
    </div>
  </html>`;

  return (
    <>
      {failed ? (
        <div role="alert">
          <p>TradingView 시세 위젯을 불러오지 못했습니다.</p>
          <button
            type="button"
            className="secondary"
            onClick={() => {
              setFailed(false);
              setAttempt(attempt + 1);
            }}
          >
            다시 불러오기
          </button>
        </div>
      ) : (
        <iframe
          key={attempt}
          className={symbol ? 'tradingview-frame detail-chart' : 'tradingview-frame'}
          title={title}
          sandbox="allow-scripts allow-same-origin allow-popups allow-popups-to-escape-sandbox"
          referrerPolicy="no-referrer"
          src={'data:text/html;charset=utf-8,' + encodeURIComponent(embedHtml)}
        />
      )}
      <p className="market-note">
        TradingView 제공 데이터는 거래소에 따라 지연되거나 표시가 제한될 수 있습니다.{' '}
        <a href={tradingViewUrl} target="_blank" rel="noreferrer">
          TradingView에서 확인
        </a>
      </p>
    </>
  );
}
