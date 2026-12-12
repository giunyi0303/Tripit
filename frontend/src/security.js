export async function sessionRequest(path, { headers, method = 'POST', ...options } = {}) {
  const csrfResponse = await fetch('/api/csrf', { cache: 'no-store' });
  if (!csrfResponse.ok) throw new Error('CSRF request failed');

  const { headerName, token } = await csrfResponse.json();
  return fetch(path, {
    ...options,
    method,
    headers: { ...headers, [headerName]: token },
  });
}

export function sessionPost(path, options) {
  return sessionRequest(path, options);
}
