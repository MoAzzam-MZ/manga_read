package app.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;

class RemoteSourceTest {

    private static Source.WorkSummary summary(String id, String title) {
        return new Source.WorkSummary(id, title, null);
    }

    @Test
    void happyPathDelegatesToAdapter() {
        SourceAdapter adapter = new SourceAdapter() {
            @Override public String type() { return "remote"; }
            @Override public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
                assertEquals("s1", sourceId);
                return new Page<>(List.of(summary("1", "One")), 0, 20, 1);
            }
            @Override public Source.WorkDetails details(String sourceId, String workId) {
                return new Source.WorkDetails(workId, sourceId, "ext", "One", null);
            }
            @Override public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
                return List.of(new Source.ChapterSummary("c1", workId, 1.0, "Ch 1"));
            }
            @Override public List<Source.PageRef> pages(String sourceId, String chapterId) {
                return List.of(new Source.PageRef(0, "/chapters/" + chapterId + "/pages/0"));
            }
            @Override public byte[] pageBytes(String sourceId, String chapterId, int index) {
                return new byte[] {1, 2, 3};
            }
        };
        RemoteSource src = new RemoteSource("s1", "remote", adapter, new CircuitBreaker(), TimeUnit.SECONDS.toMillis(30));
        assertEquals("s1", src.id());
        assertEquals("remote", src.type());
        var page = src.search("q", 0, 20);
        assertEquals(1, page.content().size());
        assertEquals("One", page.content().get(0).title());
        var details = src.details("1");
        assertEquals("One", details.title());
        var chapters = src.chapters("1");
        assertEquals(1, chapters.size());
        var pages = src.pages("c1");
        assertEquals(1, pages.size());
        assertArrayEquals(new byte[] {1, 2, 3}, src.pageBytes("c1", 0));
        var ref = src.openPage("c1", 0);
        assertEquals(0, ref.index());
        assertEquals("/chapters/c1/pages/0", ref.url());
    }

    @Test
    void trippedBreakerRejectsWithoutCallingAdapter() {
        AtomicInteger calls = new AtomicInteger();
        SourceAdapter adapter = new SourceAdapter() {
            @Override public String type() { return "remote"; }
            @Override public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
                calls.incrementAndGet();
                throw new AssertionError("should not be called");
            }
            @Override public Source.WorkDetails details(String sourceId, String workId) { throw new AssertionError(); }
            @Override public List<Source.ChapterSummary> chapters(String sourceId, String workId) { throw new AssertionError(); }
            @Override public List<Source.PageRef> pages(String sourceId, String chapterId) { throw new AssertionError(); }
            @Override public byte[] pageBytes(String sourceId, String chapterId, int index) { throw new AssertionError(); }
        };
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.trip();
        RemoteSource src = new RemoteSource("s1", "remote", adapter, breaker, TimeUnit.SECONDS.toMillis(30));
        assertThrows(UpstreamFailedException.class, () -> src.search("q", 0, 20));
        assertEquals(0, calls.get());
    }

    @Test
    void adapterTimeoutBecomesUpstreamTimeout() throws Exception {
        SourceAdapter adapter = new SourceAdapter() {
            @Override public String type() { return "remote"; }
            @Override public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
                try { Thread.sleep(10_000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                return null;
            }
            @Override public Source.WorkDetails details(String sourceId, String workId) { return null; }
            @Override public List<Source.ChapterSummary> chapters(String sourceId, String workId) { return null; }
            @Override public List<Source.PageRef> pages(String sourceId, String chapterId) { return null; }
            @Override public byte[] pageBytes(String sourceId, String chapterId, int index) { return null; }
        };
        RemoteSource src = new RemoteSource("s1", "remote", adapter, new CircuitBreaker(), 50);
        assertThrows(UpstreamTimeoutException.class, () -> src.search("q", 0, 20));
    }

    @Test
    void adapterExceptionPropagatesFromRemoteSource() {
        SourceAdapter adapter = new SourceAdapter() {
            @Override public String type() { return "remote"; }
            @Override public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
                throw new RuntimeException("boom");
            }
            @Override public Source.WorkDetails details(String sourceId, String workId) { return null; }
            @Override public List<Source.ChapterSummary> chapters(String sourceId, String workId) { return null; }
            @Override public List<Source.PageRef> pages(String sourceId, String chapterId) { return null; }
            @Override public byte[] pageBytes(String sourceId, String chapterId, int index) { return null; }
        };
        RemoteSource src = new RemoteSource("s1", "remote", adapter, new CircuitBreaker(), TimeUnit.SECONDS.toMillis(30));
        assertThrows(RuntimeException.class, () -> src.search("q", 0, 20));
    }
}
