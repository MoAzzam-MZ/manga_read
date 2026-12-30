# Phase 2 (Auth) — Status Report

**Date:** 2026-12-26  
**Branch:** `main`  
**Repo:** `/media/azzam/4/Projects/Untitled Folder`  
**Last test run:** interrupted before full verification (tests compile; last full run showed 3 remaining failures)

---

## What's implemented

### Backend (`backend/src/main/java/app/auth/`)
- `AuthController.java` — `POST /auth/login` (rate limit → authenticate → `changeSessionId()` → save security context → rotate CSRF → return `{id, username}`), `POST /auth/logout` (clear context → invalidate session → rotate CSRF), `GET /auth/me` (401 if not authenticated), `GET /auth/csrf` (bootstrap returns CSRF token + sets `XSRF-TOKEN` cookie).
- `RateLimitService.java` — per-`remoteAddr` window limiter, 5 attempts / 60s, throws `RateLimitedException` → HTTP 429. Added package-private `clear()` for test isolation.
- `SecurityConfig.java` — `permitAll` only `/health`, `/auth/login`, `/auth/csrf`; everything else `authenticated`. CSRF with `CookieCsrfTokenRepository.withHttpOnlyFalse()` + a header-based `CsrfTokenRequestHandler` (reads `X-XSRF-TOKEN`). Session fixation = `changeSessionId()`. 401 ProblemDetail entry point.

### Frontend (`frontend/src/`)
- `src/lib/api.ts` — baseURL `/api`, `credentials: "include"`, `XSRF-TOKEN` cookie → `X-XSRF-TOKEN` header on mutating requests; `getCsrf()`, `login()`, `logout()`, `me()`.
- `src/lib/auth-guard.tsx` — `ProtectedRoute` GETs `/v1/auth/me` on mount; 200 → `Outlet`, 401 → navigate `/login`.
- `src/pages/Login.tsx` — existing form (`data-testid="page-login"`), calls `getCsrf()` on mount, `POST /v1/auth/login`.
- `src/vite.config.ts` — `server.proxy { "/api": "http://localhost:8080" }`.
- `src/pages/Login.test.tsx` — MSW mocks POST `/api/v1/auth/login` (200) and GET `/api/v1/auth/csrf`; verifies navigation to `/` on successful login. **Passing 2/2.**

### Tests written
- `backend/src/test/java/app/auth/AuthControllerTest.java` — 9 tests covering public health, valid/wrong-password login, CSRF 403 on login & logout, `me` 401/200, session-ID rotation on login, rate limiting (5× 401 then 429).
- `frontend/src/pages/Login.test.tsx` — passing.

---

## Files modified / created (uncommitted)

**Modified:**
- `backend/pom.xml`, `backend/src/main/resources/application.properties`, `docker-compose.yml`, `.env.example`
- `frontend/src/App.tsx`, `frontend/src/pages/Login.tsx`, `frontend/vite.config.ts`

**New/untracked:**
- `.claude/agents/` (4 specialist agent definitions)
- `backend/.env.example`, `backend/docker-compose.yml`
- `backend/src/main/java/app/auth/` (AuthController, RateLimitService, …)
- `backend/src/main/java/app/config/` (SecurityConfig)
- `backend/src/test/java/app/auth/` (AuthControllerTest)
- `frontend/src/lib/` (api.ts, auth-guard.tsx)
- `frontend/src/pages/Login.test.tsx`

Nothing has been committed yet for the auth phase.

---

## Current test status

The last full `./mvnw -B test` run (before interruption) showed **3 remaining failures** in `AuthControllerTest`:

| Test | Expected | Got | Root cause |
|------|----------|-----|------------|
| `loginWithoutCsrfReturns403` | 403 | 200 | CSRF validation passes with cookie alone (resolved via attribute handler). |
| `logoutWithoutCsrfReturns403` | 403 | 200 | Same as above. |
| `meWithSessionReturns200` | 200 | 401 | Security context not surviving `changeSessionId()` rotation in MockMvc. |

Tests that were passing: `healthIsPublic`, `loginValidReturns200`, `loginWrongPasswordReturns401`, `meWithoutSessionReturns401`, `sessionIdChangesOnLogin`, `loginRateLimitedAfterFiveAttempts`, plus `HealthControllerTest` and `FlywayMigrationTest`.

**Note:** the compile of `SecurityConfig.java` was just changed (lambda → anonymous class for `CsrfTokenRequestHandler`) and `AuthControllerTest.java` `meWithSessionReturns200` was simplified to reuse `.session(session)` directly. These changes have **not** been re-compiled or re-tested yet.

---

## Pending tasks (in order)

1. **Verify the 3 remaining `AuthControllerTest` failures are fixed** — run `./mvnw -B test` in `backend/`. The CSRF fix (header-only token resolution) should make the two 403 tests pass; reusing `.session(session)` in `meWithSessionReturns200` should make it return 200.
2. **Launch security-reviewer agent** for a read-only security review; report high/medium findings.
3. **Fix all high/medium security-reviewer findings** before pushing (security-relevant constraint).
4. **Run `./mvnw -B verify`** and `npm test` (frontend) for auth changes.
5. **Commit auth changes to `main`** (do NOT force push; do NOT delete `origin/master`).
6. **Push to `origin/main` and confirm CI passes.**
7. **Stop before Phase 3** (do not start Phase 3 work).

---

## Security-relevant constraints (must be preserved)

- No `USER_ID` session attribute.
- No default password; startup user only from env vars `APP_AUTH_USERNAME` / `APP_AUTH_PASSWORD`.
- `.env.example`: empty placeholders only, no plaintext secrets.
- Don't edit `GlobalExceptionHandler`, `HealthController`, or files owned by other agents.
- No force push to `origin/main`; don't delete `origin/master`.
- Fix all high/medium security-reviewer findings before pushing.
- Stop before Phase 3.

---

# Phase 4 (Reader UI + progress) — Status Report

**Date:** 2026-12-30  
**Branch:** `phase/4` (not pushed)  
**Commits:** `209d6da` (feature), `a85b5fd` (backend fixes), `6a71b63` (reader fixes)  
**Status:** complete — backend 48/48, frontend 12/12, Prober re-probe passed (no deviations)

## Implemented

### Backend (`backend/src/main/java/app/progress/`)
- `ProgressEntity` / `ProgressRepository` — mapped to existing `progress` table (V1).
- `ProgressController`:
  - `GET /progress/{sourceId}/{workId}` — per-chapter map `{chapterId: {chapterId, pageIndex, completed}}`.
  - `PUT /progress/{sourceId}/{chapterId}` — validates chapter belongs to source, `pageIndex` within chapter page bounds (else 400), upserts.
  - `GET /progress/chapter/{chapterId}?sourceId=` — single-chapter progress + `workId`, so the reader can resume without already knowing the work.

### Frontend (`frontend/src/pages/Read.tsx`)
- `/read/:sourceId/:chapterId`: paged + long-strip modes, RTL/LTR, keyboard (arrows follow direction, space = next), touch swipe, preloads current + next 2 pages, resumes at last-read page, debounced PUT (~1s) and flush on `beforeunload`/unmount, next-chapter navigation on completion.
- Page images fetched with `If-None-Match` from persisted ETag, falling back to the URL on 304.
- `lib/api.ts`: exported `request`, added `saveProgress`.

### Tests
- `backend/src/test/java/app/progress/ProgressControllerTest.java` — 4 tests (map defaults, upsert, out-of-bounds 400, workId lookup).
- `frontend/src/pages/Read.test.tsx` — 10 tests: render, keyboard nav, debounced PUT, resume across reload, strip/RTL, beforeunload flush, no-flush-before-load, preload next 2 pages, next-chapter completion with state reset + blob URL revocation, If-None-Match/304.

### Reader hardening (commit `6a71b63`)
- `flush()` on unmount returns early until initial load completes with a non-empty page list; `savedRef` seeded with the loaded signature so an unchanged unmount skips a redundant PUT.
- Blob URLs tracked and revoked on chapter change/unmount; pages/index/completed/chapters/urls/loading/savedRef reset; generation counter prevents stale page fetches overwriting the next chapter.
- `goNext`/`goPrev` read `latest.current` and `nextChapterRef.current`, fixing a stale-closure race that dropped rapid ArrowRight presses.

## Evidence
- `./mvnw -B verify`: Tests run: 48, Failures: 0, Errors: 0, BUILD SUCCESS.
- `npm test`: 3 files, 12 tests passed.
- **Prober re-probe (seeded stack, all pass, no deviations):** S1 CSRF 200, S2 login 200, P0 discovery (work 1 "Probe Series", 2 chapters, 3 pages), P1 default map 0/false, P2 PUT pageIndex 2 → 200, P3 map shows 2, P4 pageIndex 9 → 400 "pageIndex must be within 0..2", P5 pageIndex -1 → 400, P6 completed true persists, P7 chapter route returns {chapterId, workId, pageIndex, completed}, P8 ETag 200 then 304, P9 persistence intact after ~10s.

## Open questions
- None blocking. Note: `progress` table is chapter-keyed (no user_id) matching the single-user design; the extra `GET /progress/chapter/{chapterId}` endpoint was added beyond the spec so the reader (which only has chapterId) can resume and find sibling chapters.
- Environment note: the running image must contain the `app/progress` classes — an image built before `209d6da` 404s on `/progress/**`. Rebuild after backend changes.
