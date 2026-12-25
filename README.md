# Manga Reader

Personal legal manga/comics web reader. Single-user.

## Stack

- Backend: Java 21, Spring Boot 4.2.1, Maven, Spring Web, Validation, Data JPA, Flyway, Caffeine
- DB: PostgreSQL 16 (Docker Compose)
- Frontend: React 19, TypeScript, Vite, React Router 7, TanStack Query 5
- Tests: JUnit 5, Mockito, Testcontainers, WireMock (backend); Vitest, React Testing Library, MSW, Playwright (frontend)

## Structure

```
/backend        Spring Boot app
/frontend       Vite + React SPA
docker-compose.yml   PostgreSQL + backend app
.env.example    Environment variable template
README.md       This file
```

## Phases

1. Skeleton, Docker, Flyway, health, CI (done)
2. Auth
3. Source interface, LocalSource, contract tests
4. Reader UI and progress
5. Library, categories, history
6. AniList
7. ArchiveSource
8. Unified search, settings, i18n
9. E2E, hardening, README

## Run locally

```bash
# Backend + Postgres
docker compose up --build

# Health
curl http://localhost:8080/api/v1/health
```

## Backend

```bash
cd backend
./mvnw -B verify        # tests + JaCoCo report
./mvnw -B test          # tests only
```

Requires a running PostgreSQL for `FlywayMigrationTest` (Testcontainers starts one automatically, Docker needed).

## Frontend

```bash
cd frontend
npm ci
npm run dev             # dev server
npm test                # vitest
```

## CI

GitHub Actions runs `./mvnw -B verify` (backend) and `npm ci && npm test` (frontend) on every push/PR. Live Archive/AniList tests are tagged and excluded.

## Content policy

Only personal files, Internet Archive items verified public domain, and AniList metadata. No scraping, no Tachiyomi extensions, no unlicensed sources. Official sites open in a new tab only.
