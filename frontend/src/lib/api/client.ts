import { ApiError } from './errors';
import { DESK_OPERATOR_HEADER, getDeskOperatorToken } from './deskOperator';

/* Máy khách HTTP duy nhất phía trình duyệt — mọi lời gọi API của client đi qua
   đây. Server component và route handler dùng lib/server/dotnet.ts.

   Gọi tới /api/* của Next và không tự gắn Authorization: cookie phiên là
   httpOnly nên trình duyệt tự đính kèm. Gặp 401 thì refresh một lần rồi thử
   lại, và mọi request 401 đồng thời dùng chung một lần refresh — nếu không, 10
   request 401 gọi refresh 10 lần, 9 lần sau chạy với refresh token đã xoay vòng
   và người dùng bị đăng xuất oan. */

const BASE = '/api';

export type QueryParams = Record<string, string | number | boolean | null | undefined>;

export interface RequestOptions {
  query?: QueryParams;
  signal?: AbortSignal;
  headers?: Record<string, string>;
}

let refreshInFlight: Promise<boolean> | null = null;

function refreshSession(): Promise<boolean> {
  if (!refreshInFlight) {
    refreshInFlight = fetch(`${BASE}/auth/refresh`, {
      method: 'POST',
      credentials: 'same-origin',
    })
      .then((res) => res.ok)
      .catch(() => false)
      .finally(() => {
        refreshInFlight = null;
      });
  }
  return refreshInFlight;
}

function buildUrl(path: string, query?: QueryParams): string {
  const url = `${BASE}${path.startsWith('/') ? path : `/${path}`}`;
  if (!query) return url;
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== null && value !== undefined && value !== '') {
      params.set(key, String(value));
    }
  }
  const qs = params.toString();
  return qs ? `${url}?${qs}` : url;
}

function requestId(): string {
  return globalThis.crypto?.randomUUID?.() ?? `req-${Date.now()}-${Math.random()}`;
}

async function send(
  method: string,
  path: string,
  body: unknown,
  options: RequestOptions,
): Promise<Response> {
  const url = buildUrl(path, options.query);
  const isAuthCall = path.startsWith('/auth/');

  const deskOperator = getDeskOperatorToken();
  const init: RequestInit = {
    method,
    credentials: 'same-origin',
    signal: options.signal,
    headers: {
      'X-Request-Id': requestId(),
      ...(deskOperator ? { [DESK_OPERATOR_HEADER]: deskOperator } : {}),
      ...options.headers,
    },
  };

  if (body !== undefined) {
    if (body instanceof FormData) {
      init.body = body;
    } else {
      init.headers = { 'Content-Type': 'application/json', ...init.headers };
      init.body = JSON.stringify(body);
    }
  }

  let res = await fetch(url, init);

  if (res.status === 401 && !isAuthCall && (await refreshSession())) {
    res = await fetch(url, init);
  }

  if (!res.ok) {
    throw await ApiError.fromResponse(res);
  }
  return res;
}

async function request<T>(
  method: string,
  path: string,
  body: unknown,
  options: RequestOptions,
): Promise<T> {
  const res = await send(method, path, body, options);
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  if (!text) return undefined as T;

  const contentType = res.headers.get('content-type') ?? '';
  return (contentType.includes('application/json') ? JSON.parse(text) : text) as T;
}

export const api = {
  get: <T>(path: string, options: RequestOptions = {}): Promise<T> =>
    request<T>('GET', path, undefined, options),
  post: <T>(path: string, body?: unknown, options: RequestOptions = {}): Promise<T> =>
    request<T>('POST', path, body, options),
  put: <T>(path: string, body?: unknown, options: RequestOptions = {}): Promise<T> =>
    request<T>('PUT', path, body, options),
  patch: <T>(path: string, body?: unknown, options: RequestOptions = {}): Promise<T> =>
    request<T>('PATCH', path, body, options),
  delete: <T>(path: string, options: RequestOptions = {}): Promise<T> =>
    request<T>('DELETE', path, undefined, options),
  /** GET trả tệp nhị phân (PDF...). Đi cùng đường refresh 401 như mọi request khác —
      một thẻ <a href> trần thì không, và phiên hết hạn sẽ mở ra trang lỗi JSON. */
  getBlob: async (path: string, options: RequestOptions = {}): Promise<Blob> =>
    (await send('GET', path, undefined, options)).blob(),
};
