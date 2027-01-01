package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ComicHubAdapterTest {

    private static final String SERIES = "https://comichubfree.com/comic/batman";
    private static final String ISSUE = "https://comichubfree.com/comic/batman/batman-issue-1";

    private static IndexHttp http(String search, String series, String pages) {
        return url -> (url.contains("/search-comic") ? search
                : url.endsWith("/all") || url.contains("chapter") ? pages
                : series).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsCartoonBoxes() {
        var adapter = new ComicHubAdapter(http("""
                <div class="cartoon-box">
                  <a href="/comic/batman"><h3>Batman</h3><img data-src="https://cdn/batman.jpg"/></a>
                </div>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-comichub", "bat", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals(SERIES, page.content().get(0).id());
        assertEquals("Batman", page.content().get(0).title());
    }

    @Test
    void chaptersAreNumberedFromTheirSlugs() {
        var adapter = new ComicHubAdapter(http("", """
                <div class="episode-list">
                  <a href="/comic/batman/batman-issue-2">Issue 2</a>
                  <a href="/comic/batman/batman-issue-1">Issue 1</a>
                  <a href="/comic/batman">Series</a>
                </div>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-comichub", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals(ISSUE, chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheAllPage() {
        var adapter = new ComicHubAdapter(http("", "<html></html>", """
                <img class="chapter_img" data-src="https://cdn/p1.jpg"/>
                <img class="chapter_img" data-src="https://cdn/p2.jpg"/>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-comichub", ISSUE);
        assertEquals(2, pages.size());
        assertEquals("https://cdn/p2.jpg", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new ComicHubAdapter(http("", "<html></html>", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-comichub", ISSUE));
    }
}
