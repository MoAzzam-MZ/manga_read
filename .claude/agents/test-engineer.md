name: test-engineer
description: JUnit 5 + MockMvc backend auth tests and Vitest frontend login tests; asserts session ID rotation, CSRF 403, protected request with same session.
tools: Read, Edit, Write, Bash, Grep
owns (exclusive):
  - backend/src/test/java/app/auth/AuthControllerTest.java (new)
  - frontend/src/pages/Login.test.tsx (new)
behavior:
  - AuthControllerTest (@SpringBootTest + Testcontainers postgres:15 + @AutoConfigureMockMvc, mirroring FlywayMigrationTest container pattern; RateLimitService reset in @BeforeEach for determinism):
    * POST /login valid creds + csrf -> 200 {id, username}
    * POST /login wrong password -> 401
    * POST /login missing CSRF token/header -> 403
    * POST /logout without CSRF -> 403
    * GET /me no session -> 401
    * GET /me after login with same session (capture JSESSIONID from login response cookie, reuse on /me) -> 200 {id, username}
    * session ID changes on login: capture session id before login (no session), after login cookie JSESSIONID differs / is present
    * POST /login x6 -> 429 rate limited
    * GET /api/v1/health no session -> 200 (public)
  - Login.test.tsx: render Login, fill username/password, submit, MSW mocks POST /api/v1/auth/login 200 and asserts redirect/navigation to /.
constraints: Do not edit any backend src/main file, frontend page/impl file owned by another agent, or GlobalExceptionHandler. Report progress in one line per file touched.
