package app.search;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.TimeUnit;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import app.metadata.MetadataProvider;
import app.source.Page;
import app.source.Source;
import app.source.SourceRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;

/**
 * Fans a search out to every active source plus AniList. Each upstream runs in
 * its own task with a shared deadline; a failure or timeout becomes an entry in
 * {@code errors[]} and never fails the whole request.
 */
@Service
public class UnifiedSearchService {

    public record SearchItem(String id, String title, String coverUrl, Boolean isAdult) {}

    public record SearchGroup(String sourceId, String kind, String type, List<SearchItem> items, long total) {}

    public record SourceError(String sourceId, ProblemDetail error) {}

    public record SearchResponse(String query, int page, int size, List<SearchGroup> groups,
                                 List<SourceError> errors) {}

    static final String ANILIST_ID = "anilist";

    private final SourceRegistry registry;
    private final MetadataProvider metadata;
    private final long timeoutMs;

    public UnifiedSearchService(SourceRegistry registry, MetadataProvider metadata,
                                @Value("${manga.search.timeout-ms:5000}") long timeoutMs) {
        this.registry = registry;
        this.metadata = metadata;
        this.timeoutMs = timeoutMs;
    }

    public SearchResponse search(String q, int page, int size) {
        List<String> ids = new ArrayList<>();
        List<Callable<SearchGroup>> tasks = new ArrayList<>();
        for (SourceRegistry.SourceInfo info : registry.all()) {
            // Catalog rows whose type has no adapter (or that are inactive) are not
            // searchable; skip them instead of adding an error entry on every search.
            try {
                registry.get(info.id());
            } catch (NotFoundException ex) {
                continue;
            }
            ids.add(info.id());
            tasks.add(() -> {
                Page<Source.WorkSummary> result = registry.get(info.id()).search(q, page, size);
                List<SearchItem> items = result.content().stream()
                        .map(w -> new SearchItem(w.id(), w.title(), w.coverUrl(), null))
                        .toList();
                return new SearchGroup(info.id(), "source", info.type(), items, result.total());
            });
        }
        ids.add(ANILIST_ID);
        tasks.add(() -> {
            Page<MetadataProvider.MediaSummary> result = metadata.search(q, page);
            List<SearchItem> items = result.content().stream()
                    .map(m -> new SearchItem(String.valueOf(m.id()), m.title(), m.coverUrl(), m.isAdult()))
                    .toList();
            return new SearchGroup(ANILIST_ID, "metadata", "anilist", items, result.total());
        });

        List<SearchGroup> groups = new ArrayList<>();
        List<SourceError> errors = new ArrayList<>();
        // close() on a virtual-thread executor waits for every task, so shutdownNow()
        // is used instead: a hung upstream must not hold the request open.
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            List<Future<SearchGroup>> futures = new ArrayList<>();
            for (Callable<SearchGroup> task : tasks) {
                futures.add(pool.submit(task));
            }
            for (int i = 0; i < futures.size(); i++) {
                Future<SearchGroup> future = futures.get(i);
                String sourceId = ids.get(i);
                try {
                    long waitNanos = Math.max(1, deadline - System.nanoTime());
                    groups.add(future.get(waitNanos, TimeUnit.NANOSECONDS));
                } catch (TimeoutException ex) {
                    future.cancel(true);
                    errors.add(new SourceError(sourceId, problem(504, "Upstream Timeout",
                            "Source timed out after " + timeoutMs + " ms", "upstream-timeout")));
                } catch (ExecutionException ex) {
                    errors.add(new SourceError(sourceId, problemFor(ex.getCause())));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    errors.add(new SourceError(sourceId, problem(504, "Upstream Timeout",
                            "Search was interrupted", "upstream-timeout")));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return new SearchResponse(q, page, size, groups, errors);
    }

    private static ProblemDetail problemFor(Throwable cause) {
        if (cause instanceof UpstreamTimeoutException) {
            return problem(504, "Upstream Timeout", cause.getMessage(), "upstream-timeout");
        }
        if (cause instanceof UpstreamFailedException) {
            return problem(502, "Upstream Failed", cause.getMessage(), "upstream-failed");
        }
        if (cause instanceof RateLimitedException) {
            return problem(429, "Rate Limited", cause.getMessage(), "rate-limited");
        }
        if (cause instanceof NotFoundException) {
            return problem(404, "Not Found", cause.getMessage(), "not-found");
        }
        String detail = cause == null || cause.getMessage() == null
                ? "Source search failed" : cause.getMessage();
        return problem(502, "Upstream Failed", detail, "upstream-failed");
    }

    private static ProblemDetail problem(int status, String title, String detail, String type) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        pd.setTitle(title);
        pd.setType(URI.create("https://manga.reader/problem/" + type));
        return pd;
    }
}
