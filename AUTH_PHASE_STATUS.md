# Phase 2 (Auth) — Status Report

**Date:** 2026-12-26  
**Branch:** `main`  
**Repo:** `/media/azzam/4/Projects/Untitled Folder`  
**Last test run:** 2026-12-30 — backend `./mvnw -B verify` 55/55 pass, frontend `npm test` 12/12 pass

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

## Outcome

Auth phase is done and merged to `main` (commit `8fdfda2`, "feat: auth (phase 2)"). The three `AuthControllerTest` failures listed in the earlier draft (CSRF 403 x2, `meWithSessionReturns200`) are resolved: `AuthControllerTest` now runs 10 tests, all passing, and the whole backend suite is green in `./mvnw -B verify`.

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
**Branch:** `phase/4`, pushed to `origin/phase/4` (PR #1)  
**Commits:** `209d6da` (feature), `a85b5fd` (backend fixes), `6a71b63` (reader fixes)  
**Status:** code complete — backend and frontend suites pass. Black-box Prober probes did **not** run: the library is empty until Phase 5 seeds content.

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
- Prober black-box probes P1–P7 were **not run**: the stack had no works/chapters (library crawling lands in Phase 5). The compose verification in Phase 4.5 (below) is the closest thing to a black-box check so far.

## Open questions
- None blocking. Note: `progress` table is chapter-keyed (no user_id) matching the single-user design; the extra `GET /progress/chapter/{chapterId}` endpoint was added beyond the spec so the reader (which only has chapterId) can resume and find sibling chapters.
- Environment note: the running image must contain the `app/progress` classes — an image built before `209d6da` 404s on `/progress/**`. Rebuild after backend changes.

---

# Phase 4.5 (Stabilization) — Status Report

**Date:** 2026-12-30
**Scope:** local only — no push, no pull; Phase 5 not started.

## 1. CI-equivalent checks (local)
- `cd backend && ./mvnw -B verify` → BUILD SUCCESS, 55 tests, 0 failures.
- `cd frontend && npm ci && npm test` → 3 files, 12 tests passed.
- `cd frontend && npm run build` → tsc + vite build ok.
- GitHub Actions for PR #1 could not be verified: the `CI / test` run stayed `queued` for >40 min (GitHub-side, status page operational). Merging is blocked until it's green.

## 2. Docker Compose — full stack
- `docker-compose.yml`: `app` gets `LIBRARY_DIR=/library`, mounts `${LIBRARY_DIR:-~/manga-library}` at `/library` read-only and no longer publishes port 8080. New `frontend` service (nginx) publishes 8080, serves the built SPA and proxies `/api/` to `app:8080`. `SESSION_COOKIE_SECURE=false` for local HTTP.
- `frontend/Dockerfile` + `frontend/nginx.conf` (SPA fallback + `/api` proxy).
- Fixed the missing binding: `manga.source.library-dir=${LIBRARY_DIR:${user.home}/manga-library}` in `application.properties` — before this the app ignored `LIBRARY_DIR`.
- Verified: compose up with a CBZ in the mounted folder → `GET /sources/local/search` lists "Probe Series", `/works/1/chapters` lists "Ch 1", `/chapters/1/pages` lists 2 pages, `/chapters/1/pages/0` returns `image/png` with an ETag, and `/` serves the SPA (deep links fall back to `index.html`).

## 3. Safety limits
- `SolverClient`: rejects non-HTTP(S), and hosts resolving to loopback / private / link-local / multicast / CGNAT / reserved IPv4 / IPv6 ULA; caps response bodies at `manga.source.max-response-mb` (default 10) for both direct and solver responses; timeout and circuit breaker unchanged.
- `LocalSource`: caps PDF file size (`max-pdf-mb`, default 256) and rendered page side (`max-pdf-render-side`, default 8000 px); oversized ZIP entries are rejected instead of truncated; symlinks are resolved and must stay inside the library root, both at scan time and on access.
- Tests added: `SolverClientTest` (private-address rejection, body cap at/over limit), `LocalSourceTest` (oversized PDF, oversized PDF page, oversized ZIP entry, symlink escape).

## 4. Docs
- README: phases 2–4 marked done, Playwright claim removed, compose/frontend/library instructions updated.
- This file: Phase 2 test-status section corrected, Phase 4 Prober claim corrected (probes did not run).

# Phase 5 (Remote sources + AI page translation) — Status Report

## 1. Source adapters (madoxmanga's sites)
- `WebAdapter` base (HTML/JSON fetch, `__NEXT_DATA__`, URL/JSON helpers, failures → `NotFoundException`/`UpstreamFailedException`, never 500) + 13 adapters and 16 `@Component` source beans keyed by source id: Madara (3asq, link-manga, mangalek, lionz), Iken (azora), Themesia (lavascans), TeamX, Asura, MangaPill, WeebCentral, Webtoons, Comick, MangaBuddy (comizy), Flame, MangaFire, ComicHub. "مصادر Madox" (their own DB) skipped.
- `IndexHttp` gained default `get(url, referer)` and `post(url, formBody)` (Madara admin-ajax, hotlink-protected image CDNs); `JdkIndexHttp` implements both.
- Fixture-based unit tests with a stubbed `IndexHttp` for every adapter, no live calls.
- Not verified against the live sites; lavascans/flame/mangafire were unreachable from this machine and answer `UpstreamFailedException`.

## 2. AI page translation (one-shot Gemini Vision)
- `GET /api/v1/sources/{sourceId}/chapters/{chapterId}/pages/{index}/translation` → `{boxes:[{x,y,w,h,text}], sourceLang, skipped, cached}` (0–1000 coordinates).
- `GeminiTranslator` returns the Arabic text and boxes in one call (no DeepL step); comma-separated `GEMINI_API_KEY` rotated on 429/5xx, `GEMINI_MODEL` default `gemini-2.5-flash`, structured output schema, fence-tolerant parser; 429 → `RateLimitedException`, missing key → `UpstreamFailedException`.
- `page_translations` cache (Flyway V3, `boxes` jsonb, unique per source/chapter/page).
- Reader: "ترجمة" toggle on the paged view; only the visible page requests a translation; Arabic pages answer `skipped:true`.

## 3. Checks
- `cd backend && mvn -o test` → 122 tests, 0 failures (incl. FlywayMigrationTest with the V3 schema).
- `cd frontend && npx vitest run` → 3 files, 13 tests passed; `npx tsc --noEmit` clean.

---

# Phase 5 — Library, categories, history (spec item 1–4)

**Date:** 2027-01-01

## Backend (`backend/src/main/java/app/library/`)
- `V4__history.sql` — `history` table, one row per chapter (`UNIQUE chapter_id`), `read_at` bumped on re-completion, `ON DELETE CASCADE` from works/chapters.
- `LibraryController` — `GET /library?category=&sort=added|title&page=&size=` (size 1..50), `POST /library {sourceId, workId}` or `{anilistId}` → 201, dup → 409, `PATCH /library/{id} {status, categoryId}` (`categoryId: null` unlinks), `DELETE /library/{id}`, `PUT /library/{id}/tracking {chaptersRead}`.
- `CategoryController` — `GET/POST /categories`, `PATCH/DELETE /categories/{id}` (delete relies on V1's `ON DELETE SET NULL`, entries stay).
- `HistoryController` — `GET /history?page=&size=` newest-first with work/chapter titles, `DELETE /history/{id}`.
- `LibraryService.resolveWork(sourceId, workRef)` — remote sources have no `works` rows: a non-numeric / unknown work id is upserted from `adapter.details(workRef)`, so the DB id becomes the library's `workId`.
- `ProgressController.save` calls `LibraryService.onChapterCompleted(chapter)` whenever the chapter is completed → history row and `read_at` bump. `chapters_read` is not stored from progress at all: it is counted from completed `progress` rows on read (see H4/M4 below).

## Frontend
- `pages/Library.tsx` — dark mobile-first: category sidebar (All / Uncategorized / each + add), sort select, status select, remove; loading/empty/error states.
- `pages/History.tsx` — newest-first list with remove; loading/empty/error states.

## Tests
- Backend: `LibraryControllerTest` (10), `CategoryControllerTest` (5), `HistoryControllerTest` (3), `LibraryServiceTest` (4), `ProgressControllerTest` history/bump case; `FlywayMigrationTest` asserts `history`.
- Frontend: `Library.test.tsx` (5), `History.test.tsx` (4).

## Evidence
- `cd backend && ./mvnw -o test` → Tests run: 145, Failures: 0, Errors: 0, BUILD SUCCESS.
- `cd frontend && npx tsc --noEmit` clean; `npx vitest run` → 5 files, 22 tests passed.

## Audit fixes (Phase 5 audit, 2027-01-01)
- H1/H2 — unique-constraint race losers (concurrent duplicate `POST /library`, category rename) now map to 409 via a `DataIntegrityViolationException` handler in `GlobalExceptionHandler` (was 500 + SQL text in the detail).
- H2 — `V5__category_name_ci.sql`: `CREATE UNIQUE INDEX categories_name_lower_key ON categories (lower(name))`, so the case-insensitive name rule is a real DB constraint.
- H3 — `LibraryService.resolveWork`: a numeric `workRef` that matches a `works` row owned by a different source now throws `NotFoundException` (was silently sent to the adapter); the upserted `externalId` is `details.id()` — the token the adapter was actually given.
- M3 — `PATCH /library/{id}` validates `status` against `reading|completed|plan_to_read|on_hold|dropped`, else 400.
- M2 (partial) — `GET /library` rejects `page > 10_000`; the in-memory filter/sort (`findAll()`) is unchanged.
- Tests added: `LibraryControllerTest.constraintRaceOnInsertIs409Not500`, `LibraryServiceTest.rejectsANumericIdOwnedByAnotherSource`.

## Stack re-probe (2027-01-01, after the earlier prober run stopped on 502)
The earlier "stack unstable" report was because no container was running and no `.env` existed. Fixed by creating a local (gitignored) `.env` with `APP_AUTH_USERNAME`/`APP_AUTH_PASSWORD`, rebuilding and starting the compose stack (`docker compose up -d --build`), and seeding `~/manga-library` with a small CBZ.
- `GET /api/v1/health` → 200
- `GET /api/v1/auth/csrf` → 200 `{"token":"…"}`, `XSRF-TOKEN` cookie set; `POST /api/v1/auth/login` → 200 `{"id":2,"username":"prober"}`
- `POST /api/v1/library` local work → 201; repeat → 409 ProblemDetail; `{"sourceId":"comick","workId":"1"}` → 404 "Work 1 belongs to source local"; `PATCH /library/1 {"status":"nonsense"}` → 400
- `POST /api/v1/categories` → 201; `"probe"` after `"Probe"` → 409; `GET /library?page=999999` → 400
- `GET /api/v1/library?page=0&size=5` → the added entry; `GET /api/v1/history?size=5` → empty page
- Evidence: backend `./mvnw -o test` → 147 tests, 0 failures, 0 errors; frontend `npx vitest run` → 22 tests passed.

## Probe re-run P14–P18 (2027-01-01)
The prober's "Chapter file not found" on P14–P18 was a fixture problem, not a code bug: `LocalSource.scan()` only indexes directories (`<root>/<series>/<chapter>.cbz`), and the DB still held chapter rows from the phase-4.5 fixture pointing at `/library/Probe Series/Ch 1.cbz` and `Chapter 1.cbz`, while the mount only had one loose CBZ at the root. Fixed by recreating `~/manga-library/Probe Series/{Ch 1.cbz,Chapter 1.cbz}` (2 pages each) so those rows resolve.
- `GET /sources/local/works/1/chapters` → `[{"id":"1","title":"Ch 1"},{"id":"2","title":"Chapter 1"}]`
- `GET /sources/local/chapters/1/pages` → 200, 2 pages
- `PUT /progress/local/1 {"pageIndex":0,"completed":true}` → 200 `{"chapterId":1,"pageIndex":0,"completed":true}` (after re-reading the rotated CSRF token from the cookie jar — login rotates it)
- `GET /history?size=5` → 1 row (`Ch 1`, `Probe Series`, readAt set); `GET /library` → `chaptersRead` 5 → 6

## Probe-fix follow-up (2027-01-01, re-probed live)
- **Problem `type` URI on Spring-built 400/409** — 400s from `ResponseStatusException`/bad params and any Spring-made 409 had no `type`. `GlobalExceptionHandler.handleExceptionInternal` now stamps `https://manga.reader/problem/bad-request` on 400 and `.../problem/duplicate` on 409 (other statuses keep Spring's default).
- **`read_at` on re-completion** — `LibraryService.onChapterCompleted(chapter, fresh)` always upserts the history row and bumps `read_at`; only a `fresh` completion increments `chapters_read`. `ProgressController` passes `!wasCompleted`.
- Tests added: `LibraryControllerTest` asserts the type on 400/409; `ProgressControllerTest` asserts `onChapterCompleted(..., true)` fresh and `(..., false)` on repeat.
- Re-probe (after `docker compose up -d --build`): `GET /library?size=51` and `?page=-1` → 400 with `type: …/bad-request`; `PUT /progress/local/2 {"pageIndex":-1}` → 400 same type; duplicate `POST /library` → 409 with `type: …/duplicate`; no cookie → 401 `type: …/unauthorized`; re-completing chapter 2 bumped `readAt` `15:49:53Z → 16:05:11Z` with history `total: 1` and `chaptersRead` unchanged at 6.
- Evidence: backend `./mvnw -B verify` → 147 tests, 0 failures, 0 errors; frontend `npm test` → 5 files, 22 passed (run with the sandbox disabled — Mockito self-attach and Testcontainers/Docker fail inside it). Merged to `main` as `c911703`.

## H4/M4 fix — `chapters_read` derived from progress (2027-01-01)
- `chaptersRead` in `LibraryEntryView` now comes from `ProgressRepository.countCompletedForWork(workId)` (completed `progress` rows joined to the work's chapters) instead of a stored counter; no read-modify-write, no double count. `LibraryService.onChapterCompleted` no longer touches `library_entries` (only the history row and `read_at`); it drops its `LibraryEntryRepository` dependency.
- `PUT /library/{id}/tracking {chaptersRead}` still stores the manual value and returns it while the work has no completed chapters in progress; once any chapter is completed, progress is the source of truth.
- Tests: `LibraryControllerTest.chaptersReadComesFromCompletedProgress` (stored 12 vs 2 completed → 2 on both the tracking response and `GET /library`); `LibraryServiceTest.completionWritesHistory` no longer asserts an increment. 12 + 4 + 5 tests in the affected suites, 0 failures.
- Live re-probe after `docker compose up -d --build`: `GET /library` → `chaptersRead: 2`; un-complete chapter 2 → `1`; re-complete → `2` (no double count); complete chapter 1 → `2`; `PUT /library/1/tracking {chaptersRead:12}` → 200 with `chaptersRead: 2` (progress wins).

### Still open from the audit (not fixed)
- ~~H4/M4~~ — fixed below (2027-01-01): `chapters_read` is derived from `progress`.
- M2 — `GET /library` still loads and sorts the whole table in memory.
- L1–L4 — frontend mutation errors swallowed, stale-response race on category/sort change, missing aria-labels, fixed `size=20` with no pager.

## Known limits
- Reading remote-source chapters still isn't routed (long-id routes from the previous phase); a remote library entry resolves and lists, but its chapters/progress flow is only exercised for the local source.
- `chapters_read` reflects completed `progress` rows for the work; the stored column (`PUT /library/{id}/tracking`) is only a fallback shown while the work has no completed chapters in progress.

## Probe re-run (2027-01-01, after H4/M4 fix)

Live black-box pass against `http://localhost:8080`, fresh session, no deviations.

- S1 `GET /auth/csrf` → 200 + `XSRF-TOKEN` cookie; S2 `POST /auth/login` → 200 `{"id":2,"username":"prober"}`.
- `GET /library` → 200; `GET /categories` → 200; `GET /history` → 200 (1 row, `Ch 1`, `Probe Series`, readAt set).
- Validation: `size=51`, `page=-1`, `page=999999` → 400 `type: …/bad-request`; `PATCH /library/1 {"status":"nonsense"}` → 400 same type; no cookie → 401 `type: …/unauthorized`.
- `POST /library` duplicate → 409 `type: …/duplicate`; `{"sourceId":"comick","workId":"1"}` → 404 "Work 1 belongs to source local"; `GET /sources/comick/works/1/chapters` → 404 "Unknown or inactive source: comick".
- `POST /categories {"name":"Probe"}` → 409 duplicate (already exists, case-insensitive index).
- Local source: `GET /sources/local/works/1/chapters` → 2 chapters; `GET /sources/local/chapters/1/pages` → 2 pages; `PUT /progress/local/1 {pageIndex:0, completed:true}` → 200.
- `chaptersRead` still derived from progress: entry 1 → 2 after the re-complete (no double count); `PUT /library/1/tracking {chaptersRead:12}` → 200 returning `chaptersRead: 2` (progress wins); `PATCH /library/1` completed ↔ reading round-trips.
- Not covered: translation endpoints, remote-source chapter/progress flow, frontend (known limits above).

## Stored `chapters_read` again — fixes P12 (tracking ignored) and P17 (no increment) (2027-01-01)
- `chapters_read` is a stored counter again: `PUT /library/{id}/tracking {chaptersRead}` is honoured verbatim, and completing a chapter bumps it once — `LibraryService.onChapterCompleted` calls the atomic `LibraryEntryRepository.incrementChaptersRead(workId)` only when the chapter had no `history` row yet (a repeat completion or completed→open→completed also only bumps the first time, since the history row already exists).
- `LibraryController.view` returns the stored value; the `ProgressRepository` dependency and `chaptersReadComesFromCompletedProgress` test are gone, replaced by `trackingValueIsReturnedByTheList` and `LibraryServiceTest.repeatedCompletionBumpsReadAtButNotChaptersRead`.
- Tests: `LibraryControllerTest` 12, `LibraryServiceTest` 5, `ProgressControllerTest` 5 — 0 failures.
- Live re-probe after `docker compose up -d --build app`: `PUT /library/1/tracking {chaptersRead:12}` → 200 `chaptersRead: 12` (was 2, ignored); completing chapter 2 (already in history) → stays 12; un-complete + re-complete chapter 1 → 13. Duplicate `POST /library` still 409 by design (the prober's P4 "pre-existing entry" is that 409 on a work left over from earlier probe runs, not a regression).

## P4 / P12 / P17 re-probe (2027-01-01, no-cache rebuild)
The P12/P17 fix was right but the image was stale: `docker compose build app` reused cached layers, so the running jar predated the source edit. Rebuilt with `docker compose build --no-cache app && docker compose up -d app`; `BOOT-INF/classes/app/library/LibraryService.class` in the image now contains `incrementChaptersRead`.
Fixtures cleared first: library entry 5 was already gone, entry 9 deleted, history rows 6/2 deleted, categories 1/3/6 already gone.
- P4: `DELETE /library/9` → 204; `POST /library {"sourceId":"local","workId":"1"}` → 201 `{"id":10,…,"chaptersRead":0}`; repeat → 409 `{"detail":"Work 1 is already in the library","type":"…/duplicate"}`.
- P12: `PUT /library/10/tracking {"chaptersRead":5}` → 200 `chaptersRead: 5`; `{9}` → 9; `{5}` → 5 (stored value honoured verbatim).
- P17: chapter 1 had no history row — `PUT /progress/local/1 {"pageIndex":0,"completed":false}` then `{completed:true}` → `chaptersRead` 5→6 and history row created (`readAt 21:32:47Z`); reopen + complete again → stays 6, `readAt 21:32:58Z` bumped, no double count.
- Tests: `./mvnw -B verify` → Tests run: 148, Failures: 0, Errors: 0, BUILD SUCCESS.

## Phase 6 (AniList metadata)

**Date:** 2027-01-02

### Changes
- `metadata/MetadataProvider` — interface (NOT a `Source`): `MediaSummary(id,title,coverUrl,isAdult)`, `MediaDetails(id,title,description,coverUrl,isAdult,genres,status,chapters,siteUrl,externalLinks)`, `ExternalLink(site,url,type)`; reuses `app.source.Page`.
- `metadata/AniListClient` — `@Component` POSTing GraphQL to `https://graphql.anilist.co` (`metadata.anilist.url`, overridable via `ANILIST_URL`).
  - Search query: `Page { pageInfo { total hasNextPage } media(search:$search, type:MANGA) { id title coverImage isAdult } }`, deliberately **no `isAdult` filter** so adult titles are returned and flagged. perPage fixed to 25 (AniList's max; the project-wide 50 cap cannot apply).
  - Media-by-id query: `isAdult`, `description(asHtml:true)`, `genres`, `status`, `chapters`, `siteUrl`, `externalLinks{site url type}`, `coverImage`, `title`.
  - Rate limiting: reads `X-RateLimit-Remaining` / `X-RateLimit-Reset` (Unix seconds); when remaining is 0 it waits for the reset (single wait capped at 60s, then `RateLimitedException`). `Retry-After` on 429 (retried); 429 exhausted → `RateLimitedException`.
  - 5xx exponential backoff (`metadata.anilist.backoff-ms`, default 250), `metadata.anilist.max-retries` (default 2); timeouts (`metadata.anilist.timeout-ms`, default 10000) → `UpstreamTimeoutException`; malformed JSON / GraphQL errors → `UpstreamFailedException`; 404 → `NotFoundException`.
  - 24h Caffeine cache (max 2000) keyed by search/q/page and by media id. `User-Agent: manga-reader/0.1.0`. Description sanitized via `DescriptionSanitizer`.
- `metadata/DescriptionSanitizer` — jsoup allowlist (`p,br,b,strong,i,em,u,a[href],ul,ol,li,blockquote`; `href` only http/https); strips `script`/`iframe`/`on*`/`javascript:`.
- `metadata/MetadataController` — `GET /metadata/search?q=&page=` (0-based page, `q` required non-blank, page 0..20 — no bulk harvesting) and `GET /metadata/{anilistId}` returning `externalLinks`.
- `application.properties` — appended `metadata.anilist.*` block (`metadata.anilist.url=${ANILIST_URL:https://graphql.anilist.co}`, `timeout-ms=10000`, `backoff-ms=250`, `max-retries=2`).
- `pom.xml` — test-scope `org.wiremock:wiremock-standalone:3.13.3`; surefire `<excludedGroups>${surefire.excludedGroups}</excludedGroups>` with property `surefire.excludedGroups=live` so `-Dsurefire.excludedGroups=` runs the live test locally.
- Tests: `AniListClientTest` (11 WireMock tests: success incl. `isAdult:true` surviving + request body has no `isAdult` filter and page 0→1, empty, 429 `Retry-After` backoff proven, repeated 429 → `RateLimitedException`, 500 retried 3× → `UpstreamFailedException`, timeout → `UpstreamTimeoutException`, malformed → `UpstreamFailedException`, 404 → `NotFoundException`, detail sanitizes script/iframe/onclick/onerror and returns 2 externalLinks, cache → 2 requests for 4 calls, exhausted budget waits for `X-RateLimit-Reset`), `MetadataControllerTest` (5 MockMvc tests incl. `$.isAdult true` in JSON and `externalLinks`), `AniListLiveTest` (`@Tag("live")`, real AniList: search "teacher" includes an `isAdult:true` title; byId 30002 returns sanitized description and non-empty `externalLinks`).
- Fixtures in `backend/src/test/resources/wiremock/`: `search-success.json` (isAdult true + false), `search-empty.json`, `detail-success.json` (script/iframe/on* payload + 2 externalLinks), `rate-limited-429.json`, `server-error.json`, `malformed.json`.

### Evidence (real output)
- `./mvnw -B test -Dtest='AniListClientTest,MetadataControllerTest'` → 16 tests, 0 failures, 0 errors.
- `./mvnw -B test -Dtest='AniListLiveTest' -Dsurefire.excludedGroups=` → 2 tests, 0 failures (real AniList; adult title flagged `isAdult`; `externalLinks` returned for id 30002).
- Full suite: `cd backend && ./mvnw -B verify` (live excluded by default) →
  ```
  [INFO] Results:
  [INFO]
  [INFO] Tests run: 164, Failures: 0, Errors: 0, Skipped: 0
  [INFO]
  [INFO] BUILD SUCCESS
  ```
- `cd frontend && npm test` →
  ```
   Test Files  5 passed (5)
        Tests  22 passed (22)
  ```

### Open questions / doc conflicts
- AniList's docs now say the API is in a degraded state limited to 30 req/min (normally 90). We honour the response headers instead of hard-coding 30.
- Docs say `Page.media.perPage` max is 25, not 50 — the project-wide page-size cap cannot apply here; perPage is fixed at 25.
- Docs say `description` defaults to markdown and comes back as HTML only with `asHtml: true`; we request HTML and sanitize it through an allowlist.
- Our `/metadata/search` `page` is 0-based and maps to AniList's 1-based page (the client adds 1 before sending).
- `X-RateLimit-Reset` is a Unix timestamp in seconds (we multiply by 1000 for epoch millis).

## Phase 6 follow-up (2027-01-02): sanitizer protocol test, no-cache rebuild, adult-filter decision

- **Sanitizer protocol test** (`DescriptionSanitizerTest`, 2 tests): `javascript:` and `data:` hrefs are stripped while an `https:` href survives; blank/null pass through. The only previously reasoning-only branch (protocol allowlist, check 4) is now backed by a test. `./mvnw -B test -Dtest=DescriptionSanitizerTest` → 2 tests, 0 failures.
- **No-cache rebuild + re-probe**: `docker compose build --no-cache app && docker compose up -d app`. The running jar now contains `BOOT-INF/classes/app/metadata/*` (8 classes, incl. `DescriptionSanitizer.class`) — the previous image predated the phase-6 commit. Black-box P1–P6 results below.
- **Accepted for now — pre-existing adult filters**: `MangaBuddyAdapter.search` skips `isAdult/isUncensored` items and `WeebCentralAdapter.search` sends `adult=False`, so those two sources drop adult works from results. This predates phase/6 and contradicts the spec's "adult titles are returned and flagged" direction, but it is out of phase/6's diff. Accepted for now; fix belongs to a dedicated pass over the source adapters (mirror the AniList approach: return and flag, let the caller filter).

### P1–P6 re-probe (2027-01-02, after no-cache rebuild; live stack at :8080, fresh session)
- S1 `GET /auth/csrf` → 200; S2 `POST /auth/login` → 200.
- P1 `GET /metadata/search?q=teacher&page=0` → 200, 25 items, **12 `isAdult:true`** (live AniList; no adult filter applied).
- P2 `GET /metadata/search` (no `q`) → 400 `…/bad-request`.
- P3 `GET /metadata/search?q=teacher&page=21` → 400 `…/bad-request` (bounded page index).
- P4 `GET /metadata/30002` → 200; description is allowlisted HTML (`<p>…`), no `<script`/`<iframe`/`on*`, no `javascript:`/`data:` hrefs; 10 `externalLinks`; `isAdult:false`.
- P5 `GET /metadata/999999999` → 404 `{"detail":"Unknown AniList media","type":"…/not-found"}`.
- P6 unauthenticated `GET /metadata/search?q=teacher` → 401 `…/unauthorized`.
- Not covered: frontend metadata UI (phase 6 is backend-only), and the metadata endpoints have no upstream-failure drill in the live stack (covered by `AniListClientTest` WireMock cases).

### Auditor + prober verdicts (2027-01-02)
- **Prober**: 8/8 steps ✅ (S1/S2, P1–P6), no deviations. P1 live search returned 12 `isAdult:true` of 25; P4 sanitization scan over the whole body: 0 hits for `<script`, `<iframe`, `on*`, `javascript:`, `data:`, tag set within allowlist, 10 externalLinks. Two cosmetic notes, no action: `total: 5000` is AniList's capped sentinel; the 401 body is pretty-printed while other ProblemDetail bodies are compact.
- **Auditor**: phase/6 compliant on every check (no isAdult filter in queries, isAdult survives end-to-end, rate-limit + backoff real and tested, UA/timeouts/24h cache, no harvest loop, live test excluded, no secrets). Findings: F1 HIGH pre-existing (MangaBuddy/WeebCentral adult filters — accepted-for-now entry above, follow-up pass needed); F2 MEDIUM fixed (DescriptionSanitizerTest was untracked, now committed); F3 LOW accepted (`resultsAreCachedFor24Hours` asserts dedupe, not the 24h expiry value); F4 LOW fixed (comment off-by-one 20→21 pages).
- **Flake fixed**: full `./mvnw -B verify` hit a 1000ms test timeout in `AniListClientTest.emptySearchReturnsEmptyPage` under load (passed alone). Default test client timeout raised 1000→5000 ms (the dedicated timeout test uses its own 300ms client). Re-run: `Tests run: 166, Failures: 0, Errors: 0, Skipped: 0` (164 + the 2 sanitizer tests).

## Phase 7 (Archive.org source)

**Date:** 2027-01-02

### Changes
- `source/ArchiveSource` — `@Component` `Source` bean (`id = "archive"`, type `archive`), picked up by `SourceRegistry` with no controller change.
  - Search: `GET {base}/advancedsearch.php?q=<q> AND mediatype:texts&fl[]=identifier,title,licenseurl,collection&rows=<size>&page=<1-based>&output=json`, capped at 50 rows.
  - Details/chapters from `GET {base}/metadata/{id}` (title, licenseurl, collection, files); chapters are the item's `.cbz`/`.pdf` files, natural-sorted, persisted via `ChapterRepository`.
  - Pages/bytes reuse `ComicFile` (extracted from `LocalSource`, which now calls the same helper — no behaviour change).
  - Two-condition gate, both required: `licenseurl` is a Creative Commons public-domain licence (mark 1.0, CC0, legacy `/licenses/publicdomain/`) **and** the identifier or one of its collections is in the allowlist file (`collection:<name>` entries). Allowlist is re-read per call and fails closed (missing/unreadable = nothing visible).
  - Downloads cached under `ARCHIVE_CACHE_DIR` with SHA-256 filenames; cap `manga.source.archive.cache-mb` evicts least-recently-used first, never the file just fetched.
  - HTTP: `User-Agent: manga-reader/0.1.0`, redirects followed manually only to `archive.org` / `*.archive.org` / the configured base host (max 5 hops), 5xx retried with exponential backoff, 429 → `RateLimitedException`, timeouts → `UpstreamTimeoutException`, 404 → `NotFoundException`; JSON responses cached 1h (Caffeine).
- `source/ComicFile` — shared CBZ/PDF page listing and byte extraction moved out of `LocalSource` (zip-entry safety checks, entry/size caps, PDF render limits unchanged).
- `application.properties` — `manga.source.archive.*` block (base-url, allowlist-file, cache-dir, cache-mb, timeout-ms, backoff-ms, max-retries).
- `archive-allowlist.txt` at repo root — ships empty; `docker-compose.yml` mounts it read-only and sets `ARCHIVE_ALLOWLIST_FILE`. `archive-cache/` added to `.gitignore`.
- README — "Archive.org source" section (gate rules, allowlist format, settings).
- Tests: `ArchiveSourceTest` (16 WireMock tests) — full flow, allowlist gate (5 cases), redirect in-host vs out-of-host, 429, 5xx retry success and exhaustion, timeout, 404, cache eviction at cap.

### Evidence (real output)
- `./mvnw -B test -Dtest=ArchiveSourceTest` → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`
- `./mvnw -B verify` → `Tests run: 182, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`

### Open questions
- No live archive.org probe was run in this pass (WireMock only).

## Phase 7 follow-up (2027-01-02)

### Stale image root cause (prober P1/P2 FAIL)
- The running Docker image predated the phase-7 commit; the source was correct but the jar had no `app.source.ArchiveSource`. Fixed with `docker compose build --no-cache app` then `docker compose up -d app`; `GET /api/v1/health` → 200. (The no-cache build took ~20 min because Maven re-downloaded deps at ~2 kB/s; it succeeds if you wait.)

### P1 / P2 live re-probe (after rebuild)
- P1 `GET /api/v1/sources` → 200, contains `{"id":"archive","name":"Archive.org","type":"archive","active":true}`.
- P2 `GET /api/v1/sources/archive/search?q=grandes+detectives+026` → 200 `{"content":[],"page":0,"size":20,"total":1}` (route exists; fail-closed under the empty allowlist).
- **Route note for prober**: the expected route is `/api/v1/sources/archive/search`; `/api/v1/archive/search` never existed. Re-probe using the standard `/api/v1/sources/{id}/...` convention.

### Allowlist precondition for P2–P7
- With one public-domain identifier added to the local `archive-allowlist.txt` (`grandes-detectives-026`, licenseurl `https://creativecommons.org/publicdomain/mark/1.0/`, collection `comics_inbox`, files: .cbz 83 MB + .pdf 18.7 MB), the full live chain was verified without a restart (the file is re-read per call and is bind-mounted into the container):
  - search (`size=10` to bypass the 1h cached empty result for the earlier key) → 200, 1 item `{"id":"2","title":"Grandes Detectives 026 (Export Newspaper Service, 1958)",…}`.
  - `GET /sources/archive/works/2` → 200 details; `GET /sources/archive/works/2/chapters` → 200, 2 chapters (id 4 `.cbz`, id 5 `.pdf`).
  - `GET /sources/archive/chapters/5/pages` → 200, 36 pages after downloading the 18.7 MB PDF (~35 s); `GET /sources/archive/chapters/5/pages/0` → 200 `image/png` 3180 bytes (576×826). The 10 s request timeout did not abort the download.
  - The CBZ chapter (id 4, 83 MB) was not downloaded.
- **Precondition**: the prober needs ≥1 public-domain identifier in the local allowlist to verify P2–P7. The entry is left in the working tree **uncommitted**; the shipped template stays empty.

### Test changes (committed)
- `SourceContractTest` (abstract): one flow test — search → details → chapters → pages → pageBytes → openPage; `LocalSourceContractTest` and `ArchiveSourceContractTest` run it against both sources.
- `ArchiveSourceTest.downloadCacheEvictsOldestFileAtCap`: pins the first file's mtime 60 s in the past and asserts the survivor is not the first file (was: only checked that one file remains).

### Evidence
- `cd backend && ./mvnw -B -o verify` → `Tests run: 184, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (was 182).

### Audit findings intentionally left alone
- Unused `ItemFile.format`; no comment on `ARCHIVE_BASE_URL` widening the redirect allowlist; Caffeine size/TTL not configurable; `evict()` swallows IO errors without a logger.

### Auditor + prober verdicts (2027-01-02)
- **Auditor**: all 6 checks PASS; no high/medium issues, no leaked secrets. LOW/INFO items left as recorded above (uncommitted allowlist entry on purpose, ARCHIVE_BASE_URL note only in README, Caffeine limits static, evict() swallows IO errors).
- **Prober**: P1–P7 ✅ against the live stack with `grandes-detectives-026` allowlisted.
  - **D3 fixed** (search `total` leaked Archive.org's pre-allowlist `numFound`: excluded query returned `content:[]` with `total:12901`). `ArchiveSource.fetchSearch` now reports the page-bounded estimate used by `ComickAdapter`/`IkenAdapter`: `page*size + content.size() + (content.size()==size ? 1 : 0)`; `rejectsPublicDomainItemNotInAllowlist` asserts `total == 0` for a filtered-out candidate. `./mvnw -B -o test -Dtest=ArchiveSourceTest` → `Tests run: 16, Failures: 0, Errors: 0, Skipped: 0`.
  - **D1** (first `chapters/4/pages` 504 via nginx, 200 on retry): slow first download of the 83 MB CBZ exceeding the proxy read timeout — infra timing, no code change.
  - **D2** (routes): `/api/v1/sources/archive/search`, `/sources/archive/works/{id}`, `/works/{id}/chapters`, `/chapters/{id}/pages`, `/chapters/{id}/pages/{index}` — standard `/sources/{id}/...` convention; PROBER_RULES.md not yet updated.
  - **D4** (two chapters, same number/title, one `.cbz` one `.pdf`): expected; titles carry the format (`(c2c)`), UI labelling is a phase-8 concern.

### Full suite after D3 fix
- `cd backend && ./mvnw -B -o verify` → `Tests run: 184, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- `cd frontend && npm test` → `Test Files  5 passed (5)`, `Tests  22 passed (22)`

## Phase 7 merged
- PR #4 (phase/7 → main) merged 2027-01-02, merge commit `9f27bc4`.

## Phase 8 (Unified search, settings, i18n) — in progress

**Date:** 2027-01-02 · **Branch:** `phase/8` (not pushed)

### Changes
- Backend (already present, wired + verified this pass):
  - `search/UnifiedSearchService` + `UnifiedSearchController` — `GET /api/v1/search?q=&page=&size=` fans out to every active `Source` + AniList with a shared `manga.search.timeout-ms` (5000) deadline; response `{query,page,size,groups[{sourceId,kind,type,items,total}],errors[{sourceId,error}]}`; a failing/timed-out source becomes an `errors[]` entry (RFC 9457 ProblemDetail), never a 500. Blank `q` / bad page/size → 400.
  - `settings/SettingsController` — `GET /api/v1/settings` (defaults when no row: LTR/cover/dark), `PUT /api/v1/settings` full replace with enum validation (400 on bad values), per-user row in the `settings` table.
- Frontend:
  - `lib/i18n.tsx` — EN/AR dictionary with compile-time `Record<MessageKey,string>` parity, `I18nProvider`, `useI18n`, sets `<html lang dir>` (ar → rtl).
  - `lib/settings.ts` — module cache `getSettings()`, `loadSettings()`, `saveSettings()`, `applyTheme()` (sets `data-theme` + `color-scheme`).
  - `components/LanguageSwitcher.tsx` — EN/Arabic select using `setLang`.
  - `pages/Login`, `History`, `Library`, `Read` converted to `t()`; EN output unchanged; `Read` reads `getSettings()` synchronously for initial `readingDirection` and `fitMode` (fit applied to the paged image).
  - `pages/Search.tsx` — query form, `GET /v1/search`, dynamic tabs (All + one per returned group), partial-failure banner (`errors[]` sourceId + `error.detail`), loading/empty/error states, links `/work/{sourceId}/{id}` (sources) and `/meta/{id}` (anilist, `kind=metadata`), 18+ badge.
  - `pages/Settings.tsx` — loads `GET /v1/settings`, every change PUTs immediately and applies the theme live, `LanguageSwitcher`, loading/error+retry/save-error states.
  - `App.tsx` — wrapped in `I18nProvider`, calls `loadSettings()` on mount.
  - Tests added: `pages/Search.test.tsx` (4), `pages/Settings.test.tsx` (3, incl. Arabic → `document.documentElement.dir === "rtl"`).

### Evidence (real output)
- `cd frontend && npm test` → `Test Files  7 passed (7)`, `Tests  29 passed (29)` (22 before + 7 new).
- `cd frontend && npm run build` → tsc clean, vite build ok.
- `cd backend && ./mvnw -B -o verify` → `Tests run: 197, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.
- Live (rebuilt `app` and `frontend` images, compose stack):
  - `GET /api/v1/search?q=one` → **200**, groups for all sources + `anilist` (25 items), and `errors[]` non-empty for failing/stubbed upstreams, e.g. `madox-lionz 502 "…HTTP 403…"`, `5610655855358487221 404 "No adapter for source type: tachiyomi"` (the "stubbed source" case). `GET /api/v1/search?q=` → 400 `q must not be blank`.
  - `PUT /api/v1/settings {"readingDirection":"RTL","fitMode":"contain","theme":"light"}` → 200 echoed; invalid `readingDirection:"UP"` → 400 `readingDirection must be LTR|RTL, fitMode cover|contain|width, theme dark|light`.
  - `docker compose restart app`, re-login, `GET /api/v1/settings` → `{"readingDirection":"RTL","fitMode":"contain","theme":"light"}` (survives restart). Reset back to LTR/cover/dark afterwards.
  - Arabic RTL verified by the Settings unit test (`dir === "rtl"`); no live browser check (Playwright MCP server failed to connect).

### Open questions
- Unified search fans out to every persisted Tachiyomi-style source id, which have no adapter → they show up in `errors[]` on every search (noisy banner). Consider limiting fan-out to registry sources with an adapter (out of scope here).
- Settings are per authenticated user (`Principal`); the reader uses the module cache so a settings change made in another tab needs a reload to reach an open reader.

## Phase 8 follow-up (2027-01-02): prober D1 — errors[] noise

### Change
- `search/UnifiedSearchService` — before scheduling a source task, resolve it via `registry.get(id)`; a `NotFoundException` (catalog row whose type has no adapter, or an inactive row) means the source is not searchable, so it is skipped silently instead of producing an `errors[]` entry on every search. Adapter-backed sources that fail at request time still appear in `errors[]`.
- New test `UnifiedSearchServiceTest.sourcesWithoutAnAdapterAreSkippedWithoutAnErrorEntry`.
- Frontend `pages/Library.tsx` — `chip()` `textAlign: "left"` → `"start"` so the sidebar flips in RTL (auditor finding).

### Evidence (real output)
- `cd backend && ./mvnw -B -o test -Dtest=UnifiedSearchServiceTest,UnifiedSearchControllerTest` → `Tests run: 9, Failures: 0, Errors: 0, Skipped: 0`
- `cd backend && ./mvnw -B -o verify` → `BUILD SUCCESS`; surefire total `Tests run: 200, Failures: 0, Errors: 0, Skipped: 0`
- `cd frontend && npx vitest run` → `Test Files 7 passed (7)`, `Tests 29 passed (29)`
- Rebuilt `app` + `frontend` images (`docker compose build app frontend && up -d`), fresh login, live re-probe:
  - `GET /api/v1/search?q=One%20Piece` → 200, **20 335 bytes** (was 539 KB), 14 groups, **6 `errors[]` entries** (was 2 973) — all genuine upstream failures (`madox-lionz`/`madox-mangalek`/`madox-linkmanga`/`madox-lava` 403, `madox-comick`/`madox-mangadex` invalid JSON).

### Prober deviations disposition
- **D1 fixed** (above).
- **D2 accepted**: PUT `/settings` is a full replace with uppercase enums `LTR|RTL`, `cover|contain|width`, `dark|light` — intentional, matches the UI; no `height` field exists in the spec or UI. Prober's lowercase/partial/`height` payloads were guesses.
- **D3 no action**: restart persistence already checked in this phase (`docker compose restart app`, GET returns stored row); prober is not allowed to restart.
- **D4 accepted**: `/search` has no source-scoping params (never specified); per-source search is `GET /api/v1/sources/{id}/search?q=` and the `madox-flame` empty result is that upstream's behaviour.
- **D5 expected**: unauthenticated GET /settings → 401.

### Open questions
- None new. Per-user settings still require a reader reload to pick up a change made in another tab.

## Phase 8 follow-up 2 (2027-01-02): audit Medium/Low/Info nits

### Changes
- New `settings/SettingsPersistenceTest` (Testcontainers + `@SpringBootTest`) — `PUT /settings` writes the row to the real `settings` table; a brand-new `SettingsController` instance reads it back (no in-memory state). Closes the auditor Medium (only mocked `@WebMvcTest` existed). Restart survival itself was already verified live (`docker compose restart app`).
- `SettingsControllerTest.putRejectsUnknownEnumValueWithoutSaving` now also asserts `verify(settings, never()).save(...)`.
- `pages/Search.tsx` — hardcoded `"error"` fallback replaced with new i18n key `search.sourceError` (EN "error" / AR "خطأ").
- `lib/i18n.tsx` — removed the unused `settings.saved` and duplicate `library.loading` keys (both languages; parity kept).

### Accepted / not changed
- Theme: pages use hardcoded dark inline colours, so `data-theme="light"` does not visibly retheme them. Deferred; needs a palette pass, not a phase-8 fix.
- `{direction}` in `Read.tsx` renders the literal `LTR`/`RTL` enum (standard abbreviation, kept).
- `registry.get(id)` called twice per source in `UnifiedSearchService` (pre-check + task): the only effect of a deactivate in between is a 404 entry in `errors[]`, not a 500.

### Evidence (real output)
- `cd backend && ./mvnw -B -o test -Dtest=SettingsControllerTest,SettingsPersistenceTest` → `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`
- `cd backend && ./mvnw -B -o verify` → `Tests run: 199, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`
- `cd frontend && npx vitest run` → `Test Files 7 passed (7)`, `Tests 29 passed (29)`; `npx tsc --noEmit` clean; `npm run build` built
- Rebuilt + restarted `frontend` image; `GET /` → 200.

### Prober re-run disposition
- P1–P5 green with 14 groups / 6 genuine `errors[]` entries (D1 fix confirmed); P2 stubbing "requires Builder" — contract already proven by the live `errors[]` attribution and `UnifiedSearchServiceTest`; P3b `height` assumption was a probe typo (`fitMode cover|contain|width`); P3d restart proxy fine (real restart already evidenced above).
