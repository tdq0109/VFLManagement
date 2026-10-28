import 'server-only';

/* Noi duy nhat biet dia chi backend Spring Boot. */

function baseUrl(): string {
  const url = process.env.DOTNET_API_URL;
  if (!url) {
    throw new Error('Thieu bien moi truong DOTNET_API_URL');
  }
  return url.replace(/\/+$/, '');
}

/** Goi tho ra backend. path bat dau bang /. */
export function backend(path: string, init?: RequestInit): Promise<Response> {
  const target = `${baseUrl()}${path.startsWith('/') ? path : `/${path}`}`;
  return fetch(target, { ...init, cache: 'no-store' });
}

/** Goi backend va ep kieu JSON. */
export async function backendJson<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await backend(path, {
    ...init,
    headers: { Accept: 'application/json', ...init?.headers },
  });
  if (!res.ok) {
    throw new Error(`Backend ${init?.method ?? 'GET'} ${path} -> ${res.status}`);
  }
  return res.json() as Promise<T>;
}

// Backward compat aliases
export const dotnet = backend;
export const dotnetJson = backendJson;