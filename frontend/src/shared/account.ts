// The account the screen shows. Personal-data requests name it, so the server can refuse a request a tab sends for
// one account after another tab signed in as someone else (a browser shares one session cookie between its tabs).
export const ACCOUNT_HEADER = 'X-QuantPilot-Account';

let shown: string | null = null;
const listeners = new Set<() => void>();

export function setShownAccount(id: string | null) {
  shown = id;
}

export function accountHeaders(): Record<string, string> {
  return shown === null ? {} : { [ACCOUNT_HEADER]: shown };
}

// The server said the session belongs to another account than the one shown: whoever owns the login state checks it.
export function onAccountChanged(listener: () => void) {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function reportAccountChanged() {
  listeners.forEach((listener) => listener());
}
