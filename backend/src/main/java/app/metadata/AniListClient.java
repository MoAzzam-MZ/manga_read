package app.metadata;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import app.source.Page;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * AniList GraphQL client. The search query deliberately has NO {@code isAdult}
 * filter so adult titles appear, and every DTO carries {@code isAdult}.
 * Rate-limit headers (X-RateLimit-Remaining/Reset, Retry-After) are honoured,
 * 5xx is retried with exponential backoff, and results are cached for 24h.
 */
@Component
public class AniListClient implements MetadataProvider {

    static final String SEARCH_QUERY = """
            query ($search: String, $page: Int, $perPage: Int) {
              Page(page: $page, perPage: $perPage) {
                pageInfo { total hasNextPage }
                media(search: $search, type: MANGA) {
                  id
                  title { romaji english native }
                  coverImage { large }
                  isAdult
                }
              }
            }
            """;

    static final String MEDIA_QUERY = """
            query ($id: Int) {
              Media(id: $id, type: MANGA) {
                id
                title { romaji english native }
                description(asHtml: true)
                coverImage { large }
                isAdult
                genres
                status
                chapters
                siteUrl
                externalLinks { site url type }
              }
            }
            """;

    /** AniList's perPage max is 25 (the project-wide page cap of 50 does not apply). */
    static final int PER_PAGE = 25;

    /** Never sleep longer than this inside one request; beyond it, fail instead of hanging. */
    private static final long MAX_WAIT_MS = 60_000;

    private final String endpoint;
    private final long timeoutMs;
    private final long backoffMs;
    private final int maxRetries;
    private final HttpClient http;
    private final Cache<String, Object> cache = Caffeine.newBuilder()
            .maximumSize(2_000)
            .expireAfterWrite(Duration.ofHours(24))
            .build();

    /** Rate-limit state from the last response, read before each following request. */
    private volatile int remaining = Integer.MAX_VALUE;
    private volatile long resetAtMs;

    public AniListClient(@Value("${metadata.anilist.url:https://graphql.anilist.co}") String endpoint,
                         @Value("${metadata.anilist.timeout-ms:10000}") long timeoutMs,
                         @Value("${metadata.anilist.backoff-ms:250}") long backoffMs,
                         @Value("${metadata.anilist.max-retries:2}") int maxRetries) {
        this.endpoint = endpoint;
        this.timeoutMs = timeoutMs;
        this.backoffMs = backoffMs;
        this.maxRetries = maxRetries;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(timeoutMs)).build();
    }

    @Override
    public Page<MediaSummary> search(String q, int page) {
        String key = "search:" + q.toLowerCase(Locale.ROOT) + ":" + page;
        return cached(key, () -> fetchSearch(q, page));
    }

    @Override
    public MediaDetails byId(long anilistId) {
        return cached("media:" + anilistId, () -> fetchMedia(anilistId));
    }

    private Page<MediaSummary> fetchSearch(String q, int page) {
        JSONObject variables = new JSONObject();
        variables.put("search", q);
        variables.put("page", page + 1); // AniList pages start at 1; our API is 0-based
        variables.put("perPage", PER_PAGE);
        JSONObject data = post(SEARCH_QUERY, variables);
        if (!(data.get("Page") instanceof JSONObject pageObj)) {
            throw new UpstreamFailedException("AniList returned no Page");
        }
        List<MediaSummary> content = new ArrayList<>();
        if (pageObj.get("media") instanceof JSONArray media) {
            for (Object entry : media) {
                if (entry instanceof JSONObject m) {
                    content.add(new MediaSummary(longValue(m.get("id")), title(m), cover(m),
                            Boolean.TRUE.equals(m.get("isAdult"))));
                }
            }
        }
        long total = pageObj.get("pageInfo") instanceof JSONObject info
                ? longValue(info.get("total")) : content.size();
        return new Page<>(content, page, PER_PAGE, total);
    }

    private MediaDetails fetchMedia(long anilistId) {
        JSONObject variables = new JSONObject();
        variables.put("id", anilistId);
        JSONObject data = post(MEDIA_QUERY, variables);
        if (!(data.get("Media") instanceof JSONObject m)) {
            throw new NotFoundException("Unknown AniList media: " + anilistId);
        }
        List<String> genres = new ArrayList<>();
        if (m.get("genres") instanceof JSONArray array) {
            for (Object g : array) {
                if (g != null) {
                    genres.add(String.valueOf(g));
                }
            }
        }
        List<ExternalLink> links = new ArrayList<>();
        if (m.get("externalLinks") instanceof JSONArray array) {
            for (Object entry : array) {
                if (entry instanceof JSONObject l && str(l.get("url")) != null) {
                    links.add(new ExternalLink(str(l.get("site")), str(l.get("url")), str(l.get("type"))));
                }
            }
        }
        return new MediaDetails(longValue(m.get("id")), title(m),
                DescriptionSanitizer.sanitize(str(m.get("description"))), cover(m),
                Boolean.TRUE.equals(m.get("isAdult")), genres, str(m.get("status")),
                m.get("chapters") instanceof Number n ? n.intValue() : null,
                str(m.get("siteUrl")), links);
    }

    /** One POST to the GraphQL endpoint with rate-limit waiting and bounded retries. */
    private JSONObject post(String query, JSONObject variables) {
        String body = requestBody(query, variables);
        int attempts = 0;
        while (true) {
            awaitBudget();
            HttpResponse<String> response;
            try {
                response = http.send(request(body), HttpResponse.BodyHandlers.ofString());
            } catch (HttpTimeoutException ex) {
                throw new UpstreamTimeoutException("AniList did not answer in " + timeoutMs + "ms");
            } catch (IOException ex) {
                throw new UpstreamFailedException("AniList request failed: " + ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new UpstreamFailedException("AniList request interrupted");
            }
            readRateLimitHeaders(response);
            int status = response.statusCode();
            if (status == 200) {
                return data(response.body());
            }
            if (status == 404) {
                throw new NotFoundException("Unknown AniList media");
            }
            if (status == 429) {
                if (attempts >= maxRetries) {
                    throw new RateLimitedException("AniList rate limit exceeded");
                }
                sleep(retryAfterMs(response));
                attempts++;
                continue;
            }
            if (status >= 500) {
                if (attempts >= maxRetries) {
                    throw new UpstreamFailedException("AniList returned HTTP " + status);
                }
                sleep(backoffMs << attempts);
                attempts++;
                continue;
            }
            throw new UpstreamFailedException("AniList returned HTTP " + status);
        }
    }

    /** Waits out an exhausted rate-limit budget (X-RateLimit-Remaining: 0) until its reset. */
    private void awaitBudget() {
        if (remaining > 0) {
            return;
        }
        long waitMs = resetAtMs - System.currentTimeMillis();
        if (waitMs <= 0) {
            return;
        }
        if (waitMs > MAX_WAIT_MS) {
            throw new RateLimitedException("AniList rate limit resets in " + (waitMs / 1000) + "s");
        }
        sleep(waitMs);
    }

    private void readRateLimitHeaders(HttpResponse<?> response) {
        response.headers().firstValue("X-RateLimit-Remaining").ifPresent(v -> {
            try {
                remaining = Integer.parseInt(v.trim());
            } catch (NumberFormatException ignored) {
                // unparseable header: keep the previous budget
            }
        });
        response.headers().firstValue("X-RateLimit-Reset").ifPresent(v -> {
            try {
                resetAtMs = Long.parseLong(v.trim()) * 1000L;
            } catch (NumberFormatException ignored) {
                // unparseable header: keep the previous reset
            }
        });
    }

    /** Retry-After wins; X-RateLimit-Reset is the fallback; otherwise wait the base backoff. */
    private long retryAfterMs(HttpResponse<?> response) {
        String header = response.headers().firstValue("Retry-After").orElse(null);
        long waitMs = -1;
        if (header != null) {
            try {
                waitMs = Long.parseLong(header.trim()) * 1000L;
            } catch (NumberFormatException ignored) {
                // fall through to the reset header
            }
        }
        if (waitMs < 0) {
            waitMs = resetAtMs - System.currentTimeMillis();
        }
        if (waitMs <= 0) {
            waitMs = backoffMs;
        }
        if (waitMs > MAX_WAIT_MS) {
            throw new RateLimitedException("AniList rate limit resets in " + (waitMs / 1000) + "s");
        }
        return waitMs;
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UpstreamFailedException("Interrupted while backing off");
        }
    }

    private HttpRequest request(String body) {
        return HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", "manga-reader/0.1.0")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static String requestBody(String query, JSONObject variables) {
        JSONObject root = new JSONObject();
        root.put("query", query);
        root.put("variables", variables);
        return root.toJSONString();
    }

    /** Parses the GraphQL envelope; errors become exceptions, never partial results. */
    private static JSONObject data(String body) {
        JSONObject root;
        try {
            root = (JSONObject) new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(body);
        } catch (Exception ex) {
            throw new UpstreamFailedException("AniList returned an unreadable reply");
        }
        if (root.get("errors") instanceof JSONArray errors && !errors.isEmpty()) {
            Object status = errors.get(0) instanceof JSONObject e ? e.get("status") : null;
            Object message = errors.get(0) instanceof JSONObject e ? e.get("message") : null;
            if (status instanceof Number n && n.intValue() == 404) {
                throw new NotFoundException("Unknown AniList media");
            }
            if (status instanceof Number n && n.intValue() == 429) {
                throw new RateLimitedException("AniList rate limit exceeded");
            }
            throw new UpstreamFailedException("AniList error: " + message);
        }
        if (!(root.get("data") instanceof JSONObject data)) {
            throw new UpstreamFailedException("AniList returned no data");
        }
        return data;
    }

    private static String title(JSONObject media) {
        if (media.get("title") instanceof JSONObject t) {
            for (String key : List.of("english", "romaji", "native")) {
                String value = str(t.get(key));
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String cover(JSONObject media) {
        return media.get("coverImage") instanceof JSONObject c ? str(c.get("large")) : null;
    }

    private static String str(Object value) {
        return value instanceof String s && !s.isBlank() ? s : null;
    }

    private static long longValue(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        Object hit = cache.getIfPresent(key);
        if (hit != null) {
            return (T) hit;
        }
        T value = loader.get();
        cache.put(key, value);
        return value;
    }
}
