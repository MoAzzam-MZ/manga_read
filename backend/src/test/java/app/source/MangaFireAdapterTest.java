package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MangaFireAdapterTest {

    private static final String SERIES = "https://mangafire.to/title/abc-one-piece";
    private static final String CHAPTER = "https://mangafire.to/title/abc-one-piece/chapter/999";

    private static IndexHttp http(String search, String chapters, String pages) {
        return url -> {
            String body;
            if (url.contains("/api/titles?")) {
                body = search;
            } else if (url.contains("/chapters?")) {
                body = chapters;
            } else if (url.contains("/api/chapters/")) {
                body = pages;
            } else {
                body = "<html></html>";
            }
            return body.getBytes(StandardCharsets.UTF_8);
        };
    }

    @Test
    void searchReadsTheApi() {
        var adapter = new MangaFireAdapter(http("""
                {"items":[{"id":"abc-one-piece","title":"One Piece","poster":{"medium":"https://cdn/op.jpg"}}]}
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-mangafire", "one", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals(SERIES, page.content().get(0).id());
        assertEquals("One Piece", page.content().get(0).title());
    }

    @Test
    void chaptersComeFromTheApi() {
        var adapter = new MangaFireAdapter(http("", """
                {"items":[{"id":"999","number":"1"},{"id":"1000","number":"2"}],"meta":{"hasNext":false}}
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-mangafire", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals("https://mangafire.to/title/abc-one-piece/chapter/999", chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheApi() {
        var adapter = new MangaFireAdapter(http("", "", """
                {"data":{"pages":["https://cdn/1.png","https://cdn/2.png"]}}
                """));
        List<Source.PageRef> pages = adapter.pages("madox-mangafire", CHAPTER);
        assertEquals(2, pages.size());
        assertEquals("https://cdn/2.png", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new MangaFireAdapter(http("", "", "{}"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-mangafire", CHAPTER));
    }
}
