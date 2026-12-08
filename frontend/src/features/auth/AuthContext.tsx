import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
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
  refresh: () => void;
};

const AuthContext = createContext<AuthContextValue | undefined>(undefined);

// Reads the login state once from the session cookie and shares it with the sidebar and the account screens.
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

  const signedIn = useCallback((user: CurrentUser) => setAuth({ status: 'signedIn', user }), []);
  const signedOut = useCallback(() => setAuth({ status: 'signedOut' }), []);
  const refresh = useCallback(() => {
    setAuth({ status: 'checking' });
    setCheck((count) => count + 1);
  }, []);
  const value = useMemo(
    () => ({ auth, signedIn, signedOut, refresh }),
    [auth, signedIn, signedOut, refresh],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error('useAuth needs an AuthProvider');
  return value;
}
