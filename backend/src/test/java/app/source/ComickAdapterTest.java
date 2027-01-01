package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ComickAdapterTest {

    private static final String CHAPTER = "https://comick.art/comic/one-piece/abc-chapter-1-en";

    private static IndexHttp http(String search, String chapters, String page) {
        return url -> {
            String body;
            if (url.contains("/api/search")) {
                body = search;
            } else if (url.contains("/chapter-list")) {
                body = chapters;
            } else {
                body = page;
            }
            return body.getBytes(StandardCharsets.UTF_8);
        };
    }

    @Test
    void searchSkipsErotica() {
        var adapter = new ComickAdapter(http("""
                {"data":[{"slug":"one-piece","title":"One Piece","default_thumbnail":"https://cdn/op.jpg"},
                {"slug":"x","title":"X","content_rating":"erotica"}]}
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-comick", "one", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals("https://comick.art/comic/one-piece", page.content().get(0).id());
        assertEquals("One Piece", page.content().get(0).title());
    }

    @Test
    void chaptersAreSortedByNumber() {
        var adapter = new ComickAdapter(http("", """
                {"data":[{"chap":"2","hid":"def","lang":"en"},{"chap":"1","hid":"abc","lang":"en"}],
                 "pagination":{"last_page":1}}
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-comick", "https://comick.art/comic/one-piece");
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals("https://comick.art/comic/one-piece/abc-chapter-1-en", chapters.get(0).id());
    }

    @Test
    void pagesComeFromSvData() {
        var adapter = new ComickAdapter(http("", "", """
                <div id="sv-data" data='{"chapter":{"images":[{"url":"https://cdn/1.jpg"},{"url":"https://cdn/2.jpg"}]}}'></div>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-comick", CHAPTER);
        assertEquals(2, pages.size());
        assertEquals("https://cdn/2.jpg", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new ComickAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-comick", CHAPTER));
    }
}
