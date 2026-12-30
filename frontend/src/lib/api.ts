const baseURL = "/api"; // proxied to http://localhost:8080 in dev (see vite.config.ts)

// Mutating requests require the XSRF token (Spring CSRF, spa() mode).
const MUTATING = /^(POST|PUT|PATCH|DELETE)$/i;

// Token from the CSRF bootstrap response; fallback when the cookie is not
// readable via document.cookie (e.g. cookie scoped to the /api/v1 context path).
let csrfToken = "";

function getCookie(name: string): string | undefined {
  return document.cookie
    .split("; ")
    .find((row) => row.startsWith(name + "="))
    ?.slice(name.length + 1);
}

export async function request(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  if (init.body !== undefined && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json");
  }
  if (MUTATING.test(String(init.method ?? "GET"))) {
    const token = csrfToken || getCookie("XSRF-TOKEN");
    if (token) headers.set("X-XSRF-TOKEN", token);
  }
  return fetch(baseURL + path, { ...init, credentials: "include", headers });
}

/**
 * Bootstrap the CSRF token: GET /api/v1/auth/csrf sets the XSRF-TOKEN cookie
 * and returns the token value. Call on app init and after login/logout, since
 * Spring rotates the token on authentication state changes.
 */
export async function getCsrf(): Promise<string> {
  const res = await request("/v1/auth/csrf");
  if (!res.ok) {
    throw new Error(`CSRF bootstrap failed: ${res.status}`);
  }
  const body = (await res.json()) as { token?: string };
  csrfToken = body?.token ?? getCookie("XSRF-TOKEN") ?? "";
  return csrfToken;
}

export async function login(username: string, password: string): Promise<Response> {
  return request("/v1/auth/login", {
    method: "POST",
    body: JSON.stringify({ username, password }),
  });
}

export async function logout(): Promise<Response> {
  return request("/v1/auth/logout", { method: "POST" });
}

export async function me(): Promise<Response> {
  return request("/v1/auth/me");
}

export async function saveProgress(
  sourceId: string,
  chapterId: string,
  pageIndex: number,
  completed: boolean
): Promise<Response> {
  return request(`/v1/progress/${sourceId}/${chapterId}`, {
    method: "PUT",
    body: JSON.stringify({ pageIndex, completed }),
    keepalive: true,
  });
}
