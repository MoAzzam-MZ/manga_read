package app.source;

import java.util.List;

/**
 * Parses one remote source family's API/HTML into the shared Source contract.
 * Implementations are defensive: malformed HTML or JSON yields a clean,
 * per-source exception, never a 500.
 */
public interface SourceAdapter {

    String type();

    Page<Source.WorkSummary> search(String sourceId, String q, int page, int size);

    Source.WorkDetails details(String sourceId, String workId);

    List<Source.ChapterSummary> chapters(String sourceId, String workId);

    List<Source.PageRef> pages(String sourceId, String chapterId);

    byte[] pageBytes(String sourceId, String chapterId, int index);
}
