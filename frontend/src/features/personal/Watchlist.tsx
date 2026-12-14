import { useState } from 'react';
import { Action, Card } from '../../shared/Panel';
import { marketDetailPath } from '../../shared/navigation';
import { InstrumentDescription } from '../market/index';
import { useAuth } from '../auth/index';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';
import { listWatchlist, removeFromWatchlist, type WatchlistItem } from './watchlistApi';

const TITLE = '관심 종목';
const GENERAL_FAILURE = '관심 종목을 해제하지 못했습니다. 잠시 후 다시 시도해 주세요.';

export default function Watchlist() {
  return (
    <RequireLogin title={TITLE}>
      <WatchlistItems />
    </RequireLogin>
  );
}

function WatchlistItems() {
  const { signedOut } = useAuth();
  const { state, reload } = useResource(listWatchlist);
  const [removing, setRemoving] = useState<string | null>(null);
  const [notice, setNotice] = useState('');

  async function remove(symbol: string) {
    setRemoving(symbol);
    setNotice('');
    try {
      const outcome = await removeFromWatchlist(symbol, new AbortController().signal);
      if (outcome.status === 'ok') reload();
      else if (outcome.status === 'signedOut') signedOut();
      else setNotice(outcome.status === 'rejected' ? outcome.message : GENERAL_FAILURE);
    } catch {
      setNotice(GENERAL_FAILURE);
    } finally {
      setRemoving(null);
    }
  }

  if (state.status === 'loading') {
    return (
      <Card title={TITLE}>
        <p role="status">관심 종목을 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (state.status !== 'ready') {
    return (
      <Card title={TITLE}>
        <p role="alert">
          {state.status === 'rejected' ? state.message : '관심 종목을 불러오지 못했습니다.'}
        </p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  const items: WatchlistItem[] = state.data.items;
  if (items.length === 0) {
    return (
      <Card title="표시할 관심 종목이 없습니다">
        <p>시장·종목 화면에서 종목을 찾아 관심 종목으로 등록해 보세요.</p>
        <Action to="/market">종목 둘러보기</Action>
      </Card>
    );
  }
  return (
    <Card title={`${TITLE} ${items.length}개`}>
      {notice && (
        <p role="alert" className="field-error">
          {notice}
        </p>
      )}
      <ul className="symbol-list">
        {items.map((item) => (
          <li key={item.symbol} className="watchlist-item">
            <a href={'#' + marketDetailPath(item.symbol, [])}>
              <InstrumentDescription instrument={item} />
            </a>
            <button
              type="button"
              className="secondary-button"
              disabled={removing !== null}
              onClick={() => void remove(item.symbol)}
            >
              {item.symbol} 관심 종목 해제
            </button>
          </li>
        ))}
      </ul>
    </Card>
  );
}
