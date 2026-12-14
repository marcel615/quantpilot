import type { WatchlistState } from './useWatchlist';

// Registers or unregisters one instrument; a signed-out visitor is pointed to the login instead.
export function WatchlistButton({
  symbol,
  watchlist,
}: {
  symbol: string;
  watchlist: WatchlistState;
}) {
  const { signedIn, symbols, loadFailed, busy, notice, toggle } = watchlist;
  const message = notice?.symbol === symbol ? notice.text : '';
  if (!signedIn) {
    return (
      <a className="secondary" href="#/login">
        로그인하고 관심 종목 등록
      </a>
    );
  }
  if (symbols === null) {
    return loadFailed ? (
      <span role="alert">관심 종목을 불러오지 못했습니다.</span>
    ) : (
      <span role="status">관심 종목을 확인하는 중입니다.</span>
    );
  }
  const registered = symbols.has(symbol);
  return (
    <>
      <button
        type="button"
        className="secondary-button"
        aria-pressed={registered}
        disabled={busy !== null}
        onClick={() => toggle(symbol)}
      >
        {registered ? `${symbol} 관심 종목 해제` : `${symbol} 관심 종목 등록`}
      </button>
      {message && (
        <span role="alert" className="field-error">
          {message}
        </span>
      )}
    </>
  );
}
