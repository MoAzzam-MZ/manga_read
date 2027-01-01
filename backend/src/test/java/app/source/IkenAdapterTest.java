package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IkenAdapterTest {

    private static IndexHttp http(String search, String post, String chapterPage) {
        return url -> (url.contains("/api/query?") ? search
                : url.contains("/api/post?") ? post
                : chapterPage).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsTheIkenApi() {
        var adapter = new IkenAdapter(http(
                "{\"posts\":[{\"postTitle\":\"Azora One\",\"slug\":\"azora-one\",\"featuredImage\":\"https://cdn/x.jpg\"}]}",
                "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-azora", "azora", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals("https://azorafly.com/series/azora-one", page.content().get(0).id());
        assertEquals("Azora One", page.content().get(0).title());
    }

    @Test
    void chaptersUseThePostSlugAndChapterApiId() {
        var adapter = new IkenAdapter(http("", """
                {"post":{"id":7,"chapters":[{"number":"2","slug":"ch-2","id":99},{"number":"1","slug":"ch-1","id":98}]}}
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-azora", "https://azorafly.com/series/azora-one");
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals("https://azorafly.com/series/azora-one/ch-1#98", chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheReaderImageAttributes() {
        var adapter = new IkenAdapter(http("", "", """
                <img data-reader-page-image data-reader-index="1" src="https://cdn/2.jpg"/>
                <img data-reader-page-image data-reader-index="0" src="https://cdn/1.jpg"/>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-azora", "https://azorafly.com/series/azora-one/ch-1#98");
        assertEquals("https://cdn/1.jpg", pages.get(0).url());
        assertEquals("https://cdn/2.jpg", pages.get(1).url());
    }

    @Test
    void emptyPostIsNotFound() {
        var adapter = new IkenAdapter(http("", "{\"post\":{}}", ""));
        assertThrows(NotFoundException.class,
                () -> adapter.details("madox-azora", "https://azorafly.com/series/none"));
    }
}
