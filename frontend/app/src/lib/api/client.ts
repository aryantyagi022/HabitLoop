import { auth } from '$lib/state/auth.svelte';

/** RFC 7807 ProblemDetail as returned by every service's GlobalExceptionHandler. */
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    public fieldErrors: Record<string, string> = {}
  ) {
    super(message);
  }
}

type Method = 'GET' | 'POST' | 'PUT' | 'DELETE';

/**
 * Single choke point for HTTP: attaches the JWT, normalises errors and logs the user
 * out on 401. Paths are relative (`/api/...`) — same origin locally (Vite proxy) and
 * on AWS (CloudFront → ALB), so the browser never needs CORS.
 */
export async function request<T>(method: Method, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth.token) headers.Authorization = `Bearer ${auth.token}`;

  let res: Response;
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(0, 'Network error — is the backend running?');
  }

  if (res.status === 401 && auth.token && !path.startsWith('/api/auth/')) {
    auth.logout('Your session expired. Please sign in again.');
  }
  if (!res.ok) {
    let problem: any = {};
    try { problem = await res.json(); } catch { /* non-JSON error body */ }
    throw new ApiError(res.status, problem.detail ?? problem.title ?? res.statusText, problem.errors ?? {});
  }
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const http = {
  get: <T>(p: string) => request<T>('GET', p),
  post: <T>(p: string, b?: unknown) => request<T>('POST', p, b),
  put: <T>(p: string, b?: unknown) => request<T>('PUT', p, b),
  del: <T>(p: string) => request<T>('DELETE', p)
};

export const qs = (params: Record<string, string | number | undefined | null>) => {
  const s = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== null && v !== '') s.set(k, String(v));
  const out = s.toString();
  return out ? `?${out}` : '';
};
