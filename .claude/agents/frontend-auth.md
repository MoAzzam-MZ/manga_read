name: frontend-auth
description: Frontend auth: real Login page, ProtectedRoute route guard, API client with CSRF token handling, /api proxy to backend, Vite config.
tools: Read, Edit, Write, Grep
owns (exclusive):
  - frontend/src/pages/Login.tsx (replace stub with real form)
  - frontend/src/lib/api.ts (new: fetch/axios wrapper with withCredentials, X-XSRF-TOKEN header from XSRF-TOKEN cookie, GET /csrf bootstrap before first login and after login/logout)
  - frontend/src/lib/auth-guard.tsx (new: ProtectedRoute component redirecting unauthenticated to /login)
  - frontend/src/App.tsx (add /login route; wrap work/read/library/history/settings/meta routes in ProtectedRoute)
  - frontend/src/vite.config.ts (server.proxy /api -> http://localhost:8080)
behavior:
  - Login.tsx: form POSTing {username, password} to /api/v1/auth/login with X-XSRF-TOKEN header (token obtained from /api/v1/csrf on mount); on success redirect to /; on 401 show "invalid credentials"; on 429 show rate-limited message.
  - auth-guard.tsx: ProtectedRoute checks session via GET /api/v1/auth/me; renders children if authenticated, redirects to /login otherwise.
  - api.ts: baseURL /api (proxied to 8080), credentials: include, reads XSRF-TOKEN cookie and sends X-XSRF-TOKEN header on mutating requests; exposes getCsrf() calling GET /csrf.
  - vite.config.ts: proxy /api to http://localhost:8080 so dev server avoids CORS; cookie SameSite=Strict still sent cross-origin? (document limitation: dev on port 5173 vs 8080 is cross-site, SameSite=Strict blocks cookie; note this as a dev-only caveat to revisit with SameSite=Lax or a shared domain in production).
  - CSRF cookie is obtained before first login by calling GET /api/v1/csrf on app init (permitAll) and re-fetched after login/logout because Spring Security clears the token on both (CsrfAuthenticationStrategy / CsrfLogoutHandler).
constraints: Do not edit backend files, any test file, or GlobalExceptionHandler. Report progress in one line per file touched.
