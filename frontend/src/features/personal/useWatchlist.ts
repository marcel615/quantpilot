import { useCallback, useEffect, useRef, useState } from 'react';
import { useAuth } from '../auth/index';
import { addToWatchlist, listWatchlist, removeFromWatchlist } from './watchlistApi';

const GENERAL_FAILURE = '관심 종목을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';

export type WatchlistState = {
  signedIn: boolean;
  // Symbols the user has registered; null until the list is known (or when it could not be read).
  symbols: ReadonlySet<string> | null;
  loadFailed: boolean;
  busy: string | null;
  notice: { symbol: string; text: string } | null;
  toggle: (symbol: string) => void;
};

// The signed-in user's watchlist for the buttons of a screen that lists instruments: it is read once and kept in step
// with the answers of the register and unregister calls.
export function useWatchlist(): WatchlistState {
  const { auth, signedOut } = useAuth();
  const signedIn = auth.status === 'signedIn';
  const userId = auth.status === 'signedIn' ? auth.user.id : null;
  // The list belongs to the account it was read for; after another account signs in it is unknown again.
  const [owned, setOwned] = useState<{ userId: string; symbols: ReadonlySet<string> } | null>(null);
  const symbols = owned !== null && owned.userId === userId ? owned.symbols : null;
  const setSymbols = useCallback(
    (update: (current: ReadonlySet<string>) => ReadonlySet<string>) =>
      setOwned((current) =>
        current === null || current.userId !== userId
          ? current
          : { userId: current.userId, symbols: update(current.symbols) },
      ),
    [userId],
  );
  const [loadFailed, setLoadFailed] = useState(false);
  const [working, setBusy] = useState<{ userId: string; symbol: string } | null>(null);
  const busy = working !== null && working.userId === userId ? working.symbol : null;
  const [notice, setNotice] = useState<WatchlistState['notice']>(null);
  const pending = useRef<AbortController | null>(null);

  useEffect(() => {
    if (userId === null) return;
    const controller = new AbortController();
    listWatchlist(controller.signal)
      .then((outcome) => {
        if (controller.signal.aborted) return;
        if (outcome.status === 'ok') {
          setOwned({ userId, symbols: new Set(outcome.data.items.map((item) => item.symbol)) });
          setLoadFailed(false);
        } else if (outcome.status === 'signedOut') signedOut();
        else setLoadFailed(true);
      })
      .catch(() => {
        if (!controller.signal.aborted) setLoadFailed(true);
      });
    return () => controller.abort();
  }, [userId, signedOut]);

  // A request begun for the previous account must not answer for the new one.
  useEffect(
    () => () => {
      pending.current?.abort();
      pending.current = null;
    },
    [userId],
  );

  const toggle = useCallback(
    (symbol: string) => {
      if (symbols === null || userId === null || pending.current) return;
      const controller = new AbortController();
      pending.current = controller;
      setBusy({ userId, symbol });
      setNotice(null);
      const registered = symbols.has(symbol);
      const change = (add: boolean) => {
        setSymbols((current) => {
          const next = new Set(current);
          if (add) next.add(symbol);
          else next.delete(symbol);
          return next;
        });
      };
      const request = registered
        ? removeFromWatchlist(symbol, controller.signal)
        : addToWatchlist(symbol, controller.signal);
      request
        .then((outcome) => {
          if (controller.signal.aborted) return;
          if (outcome.status === 'ok') change(!registered);
          else if (outcome.status === 'signedOut') signedOut();
          else if (outcome.status === 'rejected') {
            // Another tab already registered it: the list now says what is true.
            if (outcome.code === 'WATCHLIST_ALREADY_REGISTERED') change(true);
            else setNotice({ symbol, text: outcome.message });
          } else setNotice({ symbol, text: GENERAL_FAILURE });
        })
        .catch(() => {
          if (!controller.signal.aborted) setNotice({ symbol, text: GENERAL_FAILURE });
        })
        .finally(() => {
          if (pending.current === controller) {
            pending.current = null;
            setBusy(null);
          }
        });
    },
    [symbols, userId, setSymbols, signedOut],
  );

  return { signedIn, symbols, loadFailed, busy, notice, toggle };
}
