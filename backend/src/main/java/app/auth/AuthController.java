package app.auth;

import java.io.PrintWriter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Session-based auth controller.
 * <p>
 * CSRF token rotation after login and logout prevents CSRF token fixation across
 * authentication state changes (Spring Security CSRF docs).
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    public record LoginRequest(String username, String password) {
    }

    public record UserResponse(Long id, String username) {
    }

    private final AuthenticationManager authenticationManager;
    private final UserRepository users;
    private final RateLimitService rateLimitService;
    private final CookieCsrfTokenRepository csrfTokenRepository;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

    public AuthController(AuthenticationManager authenticationManager, UserRepository users,
                          RateLimitService rateLimitService, CookieCsrfTokenRepository csrfTokenRepository) {
        this.authenticationManager = authenticationManager;
        this.users = users;
        this.rateLimitService = rateLimitService;
        this.csrfTokenRepository = csrfTokenRepository;
    }

    /**
     * Bootstrap endpoint: returns the current CSRF token (header name
     * {@code X-XSRF-TOKEN} + token value) and sets the {@code XSRF-TOKEN} cookie.
     * Called by the SPA before the first login.
     */
    @GetMapping("/csrf")
    public CsrfToken csrf(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfTokenRequestAttributeHandler.class.getName());
        if (token == null) {
            token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        }
        return token;
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(@RequestBody LoginRequest credentials,
                                              HttpServletRequest request,
                                              HttpServletResponse response) {
        // rate limit before any authentication attempt
        this.rateLimitService.check(request.getRemoteAddr());
        Authentication authentication;
        try {
            authentication = this.authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(credentials.username(), credentials.password()));
        } catch (Exception rejected) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        // ensure a session exists before rotating its id (session-fixation protection);
        // changeSessionId() throws on a real container when there is no session yet
        request.getSession(true);
        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        this.securityContextRepository.saveContext(context, request, response);
        // rotate CSRF token: the pre-login token must no longer be usable
        CsrfToken rotated = this.csrfTokenRepository.generateToken(request);
        this.csrfTokenRepository.saveToken(rotated, request, response);
        User user = this.users.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Authenticated user missing: " + authentication.getName()));
        return ResponseEntity.ok(new UserResponse(user.getId(), user.getUsername()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        SecurityContextHolder.clearContext();
        jakarta.servlet.http.HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        // rotate CSRF token: the logged-out token must no longer be usable
        CsrfToken rotated = this.csrfTokenRepository.generateToken(request);
        this.csrfTokenRepository.saveToken(rotated, request, response);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        User user = this.users.findByUsername(authentication.getName())
                .orElseThrow(() -> new IllegalStateException("Authenticated user missing: " + authentication.getName()));
        return ResponseEntity.ok(new UserResponse(user.getId(), user.getUsername()));
    }
}
