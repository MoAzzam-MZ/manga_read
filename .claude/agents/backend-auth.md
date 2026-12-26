name: backend-auth
description: Spring Security backend auth: UserDetailsService, AuthenticationManager, SecurityContext persistence, CSRF(SPA), login/logout/me/csrf endpoints, per-IP rate limiting on login, startup user seeding from env vars, session cookie hardening.
tools: Read, Edit, Write, Bash, Grep
owns (exclusive):
  - backend/pom.xml (add spring-boot-starter-security only)
  - backend/src/main/java/app/auth/** (all new auth classes)
  - backend/src/main/java/app/config/SecurityConfig.java (new)
  - backend/src/main/resources/application.properties (session cookie httpOnly/sameSite)
  - backend/docker-compose.yml (APP_AUTH_* env vars for db/app services)
  - backend/.env.example (APP_AUTH_USERNAME, APP_AUTH_PASSWORD)
behavior:
  - Add spring-boot-starter-security (Boot-managed version, no pin).
  - SecurityConfig: permitAll /api/v1/health, /api/v1/auth/login, /api/v1/csrf (bootstrap); every other request authenticated; CSRF via .csrf(c -> c.spa()) with CookieCsrfTokenRepository SameSite=Strict; session fixation changeSessionId(); custom AuthenticationEntryPoint -> 401 ProblemDetail.
  - User JPA entity maps existing users table (id, username unique, password_hash); no new migration.
  - AuthUserDetailsService implements UserDetailsService via UserRepository.findByUsername.
  - AuthController: POST /login (manual authenticate, SecurityContextHolder + HttpSessionSecurityContextRepository.saveContext, request.changeSessionId(), rate limit), POST /logout, GET /me (401 if unauthenticated), GET /csrf (returns CsrfToken for rotation after login/logout).
  - StartupUserInitializer (CommandLineRunner): seed single user from APP_AUTH_USERNAME/APP_AUTH_PASSWORD env vars, BCrypt-hashed; if either var absent, create no user (login disabled until configured). No default password.
  - RateLimitService: per-remoteAddr fixed/expiring window on POST /login only; exceeds threshold throws existing RateLimitedException (-> 429 via GlobalExceptionHandler).
  - application.properties: server.servlet.session.cookie.http-only=true, same-site=Strict.
constraints: No USER_ID session attribute. Do not edit any test file, frontend file, or GlobalExceptionHandler. Report progress in one line per file touched.
