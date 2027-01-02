package app.metadata;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import app.source.Page;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** WireMock-backed tests: success, empty, 429 backoff, 500, timeout, malformed, caching. */
class AniListClientTest {

    private static WireMockServer server;

    @BeforeAll
    static void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    @AfterEach
    void reset() {
        server.resetAll();
    }

    private AniListClient client(long timeoutMs, long backoffMs, int retries) {
        return new AniListClient("http://localhost:" + server.port(), timeoutMs, backoffMs, retries);
    }

    private AniListClient client() {
        return client(5000, 1, 2);
    }

    private static String fixture(String name) {
        try (InputStream in = AniListClientTest.class.getResourceAsStream("/wiremock/" + name)) {
            assertNotNull(in, "missing fixture " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }

    private static void stubOk(String body) {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-RateLimit-Limit", "90")
                        .withHeader("X-RateLimit-Remaining", "89")
                        .withBody(body)));
    }

    @Test
    void searchCarriesIsAdultAndOmitsAnyAdultFilter() {
        stubOk(fixture("search-success.json"));

        Page<MetadataProvider.MediaSummary> page = client().search("teacher", 0);

        assertEquals(2, page.content().size());
        assertEquals(42, page.total());
        assertEquals(25, page.size());
        assertTrue(page.content().get(0).isAdult(), "adult title must stay flagged");
        assertEquals("Kocchi Muite! Sensei", page.content().get(0).title());
        assertFalse(page.content().get(1).isAdult());
        assertEquals("Teacher", page.content().get(1).title());

        String body = server.findAll(postRequestedFor(urlEqualTo("/"))).get(0).getBodyAsString();
        assertTrue(body.contains("type: MANGA"), "search must be scoped to manga");
        assertTrue(body.contains("\"page\":1"), "0-based page maps to AniList page 1");
        assertTrue(body.contains("\"perPage\":25"));
        assertFalse(body.contains("isAdult:"), "no isAdult filter may be sent: " + body);
        assertTrue(body.contains("isAdult"), "isAdult field must be requested");
    }

    @Test
    void emptySearchReturnsEmptyPage() {
        stubOk(fixture("search-empty.json"));

        Page<MetadataProvider.MediaSummary> page = client().search("zzzzznothing", 0);

        assertTrue(page.content().isEmpty());
        assertEquals(0, page.total());
    }

    @Test
    void honoursRetryAfterBackoffOn429ThenSucceeds() {
        server.stubFor(post(urlEqualTo("/")).inScenario("limit")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("Retry-After", "1")
                        .withHeader("X-RateLimit-Limit", "90")
                        .withHeader("X-RateLimit-Remaining", "0")
                        .withHeader("X-RateLimit-Reset",
                                String.valueOf(Instant.now().getEpochSecond() + 1))
                        .withBody(fixture("rate-limited-429.json")))
                .willSetStateTo("ok"));
        server.stubFor(post(urlEqualTo("/")).inScenario("limit")
                .whenScenarioStateIs("ok")
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(fixture("search-success.json"))));

        long start = System.nanoTime();
        Page<MetadataProvider.MediaSummary> page = client().search("teacher", 0);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertEquals(2, page.content().size());
        assertTrue(elapsedMs >= 1000, "backoff must wait for Retry-After, waited " + elapsedMs + "ms");
        server.verify(2, postRequestedFor(urlEqualTo("/")));
    }

    @Test
    void repeated429GivesUpAsRateLimited() {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(429)
                        .withHeader("Retry-After", "0")
                        .withBody(fixture("rate-limited-429.json"))));

        assertThrows(RateLimitedException.class, () -> client(1000, 1, 2).search("teacher", 0));
        server.verify(3, postRequestedFor(urlEqualTo("/")));
    }

    @Test
    void serverErrorIsRetriedWithBackoffThenFails() {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody(fixture("server-error.json"))));

        assertThrows(UpstreamFailedException.class, () -> client(1000, 5, 2).search("teacher", 0));
        server.verify(3, postRequestedFor(urlEqualTo("/")));
    }

    @Test
    void slowResponseBecomesUpstreamTimeout() {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(200)
                        .withFixedDelay(1500)
                        .withBody(fixture("search-success.json"))));

        assertThrows(UpstreamTimeoutException.class, () -> client(300, 1, 0).search("teacher", 0));
    }

    @Test
    void malformedBodyBecomesUpstreamFailed() {
        stubOk(fixture("malformed.json"));

        assertThrows(UpstreamFailedException.class, () -> client().search("teacher", 0));
    }

    @Test
    void unknownIdBecomesNotFound() {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(404)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":null,\"errors\":[{\"message\":\"Not Found.\",\"status\":404}]}")));

        assertThrows(NotFoundException.class, () -> client().byId(999_999_999L));
    }

    @Test
    void detailSanitizesDescriptionAndReturnsExternalLinks() {
        stubOk(fixture("detail-success.json"));

        MetadataProvider.MediaDetails details = client().byId(88268L);

        assertTrue(details.isAdult());
        assertEquals("Look This Way, Teacher!", details.title());
        assertEquals("RELEASING", details.status());
        assertEquals(List.of("Romance", "Slice of Life"), details.genres());
        assertEquals(12, details.chapters());

        String description = details.description();
        assertTrue(description.contains("<p>") && description.contains("<b>world</b>"), description);
        assertTrue(description.contains("<a href=\"https://example.com\">link</a>"), description);
        assertFalse(description.contains("script"), description);
        assertFalse(description.contains("iframe"), description);
        assertFalse(description.contains("onclick"), description);
        assertFalse(description.contains("onerror"), description);

        assertEquals(2, details.externalLinks().size());
        assertEquals("MangaUpdates", details.externalLinks().get(0).site());
        assertEquals("https://www.mangaupdates.com/series.html?id=1",
                details.externalLinks().get(0).url());
    }

    @Test
    void resultsAreCachedFor24Hours() {
        server.stubFor(post(urlEqualTo("/")).withRequestBody(containing("\"search\""))
                .willReturn(aResponse().withStatus(200).withBody(fixture("search-success.json"))));
        server.stubFor(post(urlEqualTo("/")).withRequestBody(containing("Media(id:"))
                .willReturn(aResponse().withStatus(200).withBody(fixture("detail-success.json"))));

        AniListClient c = client();
        c.search("teacher", 0);
        c.search("teacher", 0);
        c.byId(88268L);
        c.byId(88268L);

        server.verify(2, postRequestedFor(urlEqualTo("/")));
    }

    @Test
    void exhaustedBudgetWaitsForRateLimitReset() {
        server.stubFor(post(urlEqualTo("/"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("X-RateLimit-Remaining", "0")
                        .withHeader("X-RateLimit-Reset",
                                String.valueOf(Instant.now().getEpochSecond() + 2))
                        .withBody(fixture("search-empty.json"))));

        AniListClient c = client();
        c.search("a", 0);
        long start = System.nanoTime();
        c.search("b", 0);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(elapsedMs >= 1000, "must wait for X-RateLimit-Reset, waited " + elapsedMs + "ms");
    }
}
