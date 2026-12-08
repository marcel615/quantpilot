// Spring Security keeps the CSRF token in a readable cookie; state-changing session requests echo it in a header.
const COOKIE = 'XSRF-TOKEN';
const HEADER = 'X-XSRF-TOKEN';

function readToken(): string | undefined {
  for (const part of document.cookie.split(';')) {
    const [name, ...value] = part.trim().split('=');
    if (name === COOKIE) return decodeURIComponent(value.join('='));
  }
  return undefined;
}

// Asks the server for a token first when the cookie is missing, e.g. on the first visit or after a login replaced it.
export async function csrfHeaders(signal: AbortSignal): Promise<Record<string, string>> {
  let token = readToken();
  if (token === undefined) {
    await fetch('/api/auth/csrf', { signal });
    token = readToken();
  }
  return token === undefined ? {} : { [HEADER]: token };
}
