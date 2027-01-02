package app.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Shared Source contract: the same assertions run against every implementation
 * ({@link LocalSourceContractTest}, {@link ArchiveSourceContractTest}). Each
 * fixture exposes exactly one work with one CBZ chapter of two {@link #PNG} pages.
 */
abstract class SourceContractTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1};

    abstract Source source();

    abstract String searchTerm();

    abstract String expectedTitle();

    abstract String expectedChapterTitle();

    @Test
    void searchDetailsChaptersPagesBytesFlow() {
        Source s = source();

        Page<Source.WorkSummary> results = s.search(searchTerm(), 0, 20);
        assertEquals(1, results.content().size());
        String workId = results.content().get(0).id();
        assertEquals(expectedTitle(), results.content().get(0).title());

        Source.WorkDetails details = s.details(workId);
        assertEquals(workId, details.id());
        assertEquals(expectedTitle(), details.title());

        List<Source.ChapterSummary> chapters = s.chapters(workId);
        assertEquals(1, chapters.size());
        assertEquals(expectedChapterTitle(), chapters.get(0).title());
        String chapterId = chapters.get(0).id();

        List<Source.PageRef> pages = s.pages(chapterId);
        assertEquals(2, pages.size());
        assertEquals(0, pages.get(0).index());
        assertArrayEquals(PNG, s.pageBytes(chapterId, 0));
        assertArrayEquals(PNG, s.pageBytes(chapterId, 1));

        assertEquals(1, s.openPage(chapterId, 1).index());
    }
}
