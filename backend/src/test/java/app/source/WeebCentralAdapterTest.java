package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WeebCentralAdapterTest {

    private static final String SERIES = "https://weebcentral.com/series/AB123";
    private static final String CHAPTER = "https://weebcentral.com/chapters/CH001";

    private static IndexHttp http(String search, String list, String images) {
        return url -> (url.contains("/search/data") ? search
                : url.contains("/images") ? images
                : list).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsSeriesCards() {
        var adapter = new WeebCentralAdapter(http("""
                <article>
                  <a href="https://weebcentral.com/series/AB123"><img alt="One Piece Cover" src="https://cdn/op.jpg"/></a>
                </article>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-weebcentral", "one", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals(SERIES, page.content().get(0).id());
        assertEquals("One Piece", page.content().get(0).title());
    }

    @Test
    void chaptersComeFromTheFullList() {
        var adapter = new WeebCentralAdapter(http("", """
                <a href="https://weebcentral.com/chapters/CH002">Chapter 2</a>
                <a href="https://weebcentral.com/chapters/CH001">Chapter 1</a>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-weebcentral", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals(CHAPTER, chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheImagesEndpoint() {
        var adapter = new WeebCentralAdapter(http("", "", """
                <img src="https://cdn/pages/1.png"/><img src="https://cdn/pages/2.png"/>
                <img src="https://cdn/logo.png"/>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-weebcentral", CHAPTER);
        assertEquals(2, pages.size());
        assertEquals("https://cdn/pages/2.png", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new WeebCentralAdapter(http("", "<html></html>", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-weebcentral", CHAPTER));
    }
}
