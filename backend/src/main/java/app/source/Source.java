package app.source;

import java.util.List;

/**
 * A source of works, chapters and pages. Implementations are beans collected by
 * {@link SourceRegistry} and addressed by their opaque {@link #id()}; file paths
 * never leak into Source method arguments or JSON output.
 */
public interface Source {

    String id();

    default String name() {
        return id();
    }

    String type();

    Page<WorkSummary> search(String q, int page, int size);

    WorkDetails details(String workId);

    List<ChapterSummary> chapters(String workId);

    List<PageRef> pages(String chapterId);

    byte[] pageBytes(String chapterId, int index);

    /**
     * Mark a page as opened for reading and return its reference, so the client can
     * fetch the image bytes next.
     */
    PageRef openPage(String chapterId, int index);

    record WorkSummary(String id, String title, String coverUrl) {}

    record WorkDetails(String id, String sourceId, String externalId, String title, String coverUrl) {}

    record ChapterSummary(String id, String workId, double number, String title) {}

    record PageRef(int index, String url) {}
}
