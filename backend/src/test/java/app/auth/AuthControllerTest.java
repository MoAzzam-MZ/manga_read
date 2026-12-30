package app.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "manga.source.sync-on-startup=false")
@Testcontainers
class AuthControllerTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("manga_reader")
            .withUsername("manga_reader")
            .withPassword("manga_reader");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository users;

    @Autowired
    private RateLimitService rateLimitService;

    private MockMvc mockMvc;
    private MockHttpSession session;
    private String csrfToken;
    private String csrfCookie;

    @BeforeEach
    void setUp() {
        // The Spring Security filter chain is not auto-registered on the MockMvc
        // servlet context, so add it explicitly so CSRF enforcement and session
        // security context persistence apply to the requests under test.
        mockMvc = webAppContextSetup(webApplicationContext)
                .addFilters(webApplicationContext.getBean("springSecurityFilterChain", Filter.class))
                .build();
        session = new MockHttpSession();
        rateLimitService.clear();
        users.deleteAll();
        User testUser = new User();
        testUser.setUsername("reader");
        testUser.setPasswordHash(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("password123"));
        users.save(testUser);
    }

    private String loginBody(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    /** Bootstrap a CSRF token and cookie from /auth/csrf for use in subsequent POST requests. */
    private void bootstrapCsrf() throws Exception {
        MvcResult result = mockMvc.perform(get("/auth/csrf").session(session)).andReturn();
        String body = result.getResponse().getContentAsString();
        csrfToken = body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        csrfCookie = setCookie.replaceAll(".*XSRF-TOKEN=([^;]+).*", "$1");
    }

    @Test
    void healthIsPublic() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk());
    }

    @Test
    void loginValidReturns200() throws Exception {
        bootstrapCsrf();
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "password123")))
                .andExpect(status().isOk());
    }

    @Test
    void loginWrongPasswordReturns401() throws Exception {
        bootstrapCsrf();
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "wrong")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithoutCsrfReturns403() throws Exception {
        // No XSRF-TOKEN cookie, no X-XSRF-TOKEN header → 403
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "password123")))
                .andExpect(status().isForbidden());
    }

    @Test
    void logoutWithoutCsrfReturns403() throws Exception {
        // No XSRF-TOKEN cookie, no X-XSRF-TOKEN header → 403
        mockMvc.perform(post("/auth/logout")
                        .session(session))
                .andExpect(status().isForbidden());
    }

    @Test
    void spoofedXForwardedForStillRateLimited() throws Exception {
        bootstrapCsrf();
        // 5 wrong logins from same remoteAddr → 401 each
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/auth/login")
                            .session(session)
                            .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                            .header("X-XSRF-TOKEN", csrfToken)
                            .header("X-Forwarded-For", "1.2.3.4")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody("reader", "wrong")))
                    .andExpect(status().isUnauthorized());
        }
        // 6th attempt with spoofed X-Forwarded-For → still 429 (rate limit uses remoteAddr)
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .header("X-Forwarded-For", "9.9.9.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "wrong")))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void meWithoutSessionReturns401() throws Exception {
        mockMvc.perform(get("/auth/me")
                        .session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meWithSessionReturns200() throws Exception {
        bootstrapCsrf();
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "password123")))
                .andExpect(status().isOk());

        // changeSessionId() rotates the session ID in place; the security context
        // is saved to the same session, so re-using it on /me should return 200.
        mockMvc.perform(get("/auth/me")
                        .session(session))
                .andExpect(status().isOk());
    }

    @Test
    void sessionIdChangesOnLogin() throws Exception {
        bootstrapCsrf();

        String jsessionBefore = session.getId();

        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "password123")))
                .andExpect(status().isOk());

        String jsessionAfter = session.getId();

        assertThat(jsessionAfter).isNotEqualTo(jsessionBefore);
    }

    @Test
    void loginRateLimitedAfterFiveAttempts() throws Exception {
        bootstrapCsrf();
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/auth/login")
                            .session(session)
                            .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                            .header("X-XSRF-TOKEN", csrfToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(loginBody("reader", "wrong")))
                    .andExpect(status().isUnauthorized());
        }
        // 6th attempt from the same remote address → 429
        mockMvc.perform(post("/auth/login")
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfCookie))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("reader", "wrong")))
                .andExpect(status().isTooManyRequests());
    }
}
