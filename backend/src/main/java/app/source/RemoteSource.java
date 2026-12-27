package app.source;

import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Wraps a {@link SourceAdapter} with per-source isolation: a 30s timeout and a
 * circuit breaker (3 consecutive failures → degraded for 10 min, then one probe).
 * One source's failure never fails another source or the batch.
 */
public class RemoteSource implements Source {

    private final String id;
    private final String type;
    private final SourceAdapter adapter;
    private final CircuitBreaker breaker;
    private final long timeoutMillis;

    public RemoteSource(String id, String type, SourceAdapter adapter, CircuitBreaker breaker,
                        long timeoutMillis) {
        this.id = id;
        this.type = type;
        this.adapter = adapter;
        this.breaker = breaker;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String type() {
        return type;
    }

    @Override
    public Page<Source.WorkSummary> search(String q, int page, int size) {
        return call(() -> adapter.search(id, q, page, size));
    }

    @Override
    public Source.WorkDetails details(String workId) {
        return call(() -> adapter.details(id, workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String workId) {
        return call(() -> adapter.chapters(id, workId));
    }

    @Override
    public List<Source.PageRef> pages(String chapterId) {
        return call(() -> adapter.pages(id, chapterId));
    }

    @Override
    public byte[] pageBytes(String chapterId, int index) {
        return call(() -> adapter.pageBytes(id, chapterId, index));
    }

    @Override
    public Source.PageRef openPage(String chapterId, int index) {
        return new Source.PageRef(index, "/chapters/" + chapterId + "/pages/" + index);
    }

    private <T> T call(Callable<T> op) {
        breaker.before();
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<T> future = pool.submit(op::call);
            try {
                T result = future.get(timeoutMillis, TimeUnit.MILLISECONDS);
                breaker.recordSuccess();
                return result;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                breaker.recordFailure();
                throw new UpstreamTimeoutException("Source " + id + " interrupted");
            } catch (TimeoutException ex) {
                future.cancel(true);
                breaker.recordFailure();
                throw new UpstreamTimeoutException("Source " + id + " timed out after " + timeoutMillis + "ms");
            } catch (java.util.concurrent.ExecutionException ex) {
                breaker.recordFailure();
                Throwable cause = ex.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new UpstreamFailedException("Source " + id + " failed: " + cause.getMessage());
            }
        }
    }
}
