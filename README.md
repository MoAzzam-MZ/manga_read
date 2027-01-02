# Manga Reader

Personal legal manga/comics web reader. Single-user.

## Stack

- Backend: Java 21, Spring Boot 4.2.1, Maven, Spring Web, Validation, Data JPA, Flyway, Caffeine
- DB: PostgreSQL 15 (Docker Compose)
- Frontend: React 19, TypeScript, Vite, React Router 7, TanStack Query 5
- Tests: JUnit 5, Mockito, Testcontainers (backend); Vitest, React Testing Library, MSW (frontend)

## Structure

```
/backend        Spring Boot app
/frontend       Vite + React SPA (+ nginx image that proxies /api to backend)
docker-compose.yml   PostgreSQL + backend app + frontend
.env.example    Environment variable template
README.md       This file
```

## Phases

1. Skeleton, Docker, Flyway, health, CI (done)
2. Auth (done)
3. Source interface, LocalSource, contract tests (done)
4. Reader UI and progress (done)
5. Library, categories, history (done)
6. AniList (done)
7. ArchiveSource (done)
8. Unified search, settings, i18n (done)
9. E2E, hardening, README

## Run locally

```bash
# Full stack: Postgres + backend + frontend (frontend on http://localhost:8080)
# LIBRARY_DIR defaults to ~/manga-library and is mounted read-only into the backend.
LIBRARY_DIR=~/manga-library docker compose up --build

# Health (proxied through the frontend container)
curl http://localhost:8080/api/v1/health
```

The library is read once per app start: `<LIBRARY_DIR>/<series>/<chapter>.cbz|.pdf`. Restart the stack after adding files.

## Backend

```bash
cd backend
./mvnw -B verify        # tests
./mvnw -B test          # tests only
```

Requires a running PostgreSQL for `FlywayMigrationTest` (Testcontainers starts one automatically, Docker needed).

## Frontend

```bash
cd frontend
npm ci
npm run dev             # dev server
npm test                # vitest
npm run build           # production bundle (tsc + vite build)
```

## CI

GitHub Actions runs `./mvnw -B verify` (backend) and `npm ci && npm test` (frontend) on every push/PR.

## Archive.org source

`GET /api/v1/sources/archive/search?q=...` searches archive.org; an item is only shown when **both** are true:

1. its `licenseurl` is a Creative Commons public-domain license (CC0, Public Domain Mark or the legacy `publicdomain` URL), and
2. its identifier, or one of its collections, is listed in the allowlist file.

The allowlist file (`ARCHIVE_ALLOWLIST_FILE`, default `archive-allowlist.txt`) ships **empty** — nothing is visible until you add entries. Format, one per line:

```
grandes-detectives-026        # item identifier
collection:comics_inbox       # every item in that collection
# blank lines and # comments are ignored
```

Other settings: `ARCHIVE_CACHE_DIR` (downloaded CBZ/PDF cache, default `archive-cache`), `manga.source.archive.cache-mb` (cache cap, oldest files evicted first, default 1024), `ARCHIVE_BASE_URL` (override only for tests; defaults to `https://archive.org`). Requests send `User-Agent: manga-reader/0.1.0`, retry 5xx with exponential backoff, and follow redirects only within `*.archive.org`.

## Content policy

Personal files and locally stored content. The source catalog syncs extension indexes from the Suwayomi/tachiyomi-extension and keiyoushi GitHub repos; remote source fetching goes through a Cloudflare-solver client. You are responsible for only reading content you have the right to.
