import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import { fetchCurrentUser, type CurrentUser } from './sessionApi';

export type AuthState =
  | { status: 'checking' }
  | { status: 'signedIn'; user: CurrentUser }
  | { status: 'signedOut' }
  | { status: 'unavailable' };

type AuthContextValue = {
  auth: AuthState;
  signedIn: (user: CurrentUser) => void;
  signedOut: () => void;
  // Shows the check in progress, e.g. after the user asked to try again.
  refresh: () => void;
  // Checks again while keeping the current state on screen until the answer arrives.
  revalidate: () => void;
};

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

// Reads the login state from the session cookie and shares it with the sidebar and the account screens. The session
// can end elsewhere (another device signing out everywhere, expiry), so it is checked again when the tab comes back
// into view and when an account screen opens.
export function AuthProvider({ children }: { children: ReactNode }) {
  const [auth, setAuth] = useState<AuthState>({ status: 'checking' });
  const [check, setCheck] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    fetchCurrentUser(controller.signal)
      .then((result) => {
        setAuth(result.status === 'failed' ? { status: 'unavailable' } : result);
      })
      .catch(() => {
        if (!controller.signal.aborted) setAuth({ status: 'unavailable' });
      });
    return () => controller.abort();
  }, [check]);

  const revalidate = useCallback(() => setCheck((count) => count + 1), []);

  useEffect(() => {
    function onVisible() {
      if (document.visibilityState === 'visible') revalidate();
    }
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [revalidate]);

  const signedIn = useCallback((user: CurrentUser) => setAuth({ status: 'signedIn', user }), []);
  const signedOut = useCallback(() => setAuth({ status: 'signedOut' }), []);
  const refresh = useCallback(() => {
    setAuth({ status: 'checking' });
    revalidate();
  }, [revalidate]);
  const value = useMemo(
    () => ({ auth, signedIn, signedOut, refresh, revalidate }),
    [auth, signedIn, signedOut, refresh, revalidate],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

// The login state for a screen that acts on the account, checked again when the screen opens.
export function useFreshAuth() {
  const value = useAuth();
  const { revalidate } = value;
  const initialStatus = useRef(value.auth.status);
  // The first check of the app may still be running; otherwise ask again so a session ended elsewhere shows.
  useEffect(() => {
    if (initialStatus.current !== 'checking') revalidate();
  }, [revalidate]);
  return value;
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error('useAuth needs an AuthProvider');
  return value;
}
