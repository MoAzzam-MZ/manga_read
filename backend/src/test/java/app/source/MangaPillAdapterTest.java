package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MangaPillAdapterTest {

    private static IndexHttp http(String search, String series, String chapter) {
        return url -> (url.contains("/search?") ? search
                : url.contains("/chapters/") ? chapter
                : series).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsMangaCards() {
        var adapter = new MangaPillAdapter(http("""
                <a href="/manga/12/one-piece"><img alt="One Piece" data-src="https://cdn/op.jpg"/></a>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-mangapill", "one", 0, 10);
        assertEquals("https://mangapill.com/manga/12/one-piece", page.content().get(0).id());
        assertEquals("One Piece", page.content().get(0).title());
    }

    @Test
    void chaptersReadTheirNumbers() {
        var adapter = new MangaPillAdapter(http("", """
                <a href="/chapters/100-1000-one-piece">Chapter 1000</a>
                <a href="/chapters/100-999-one-piece">Chapter 999</a>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-mangapill", "https://mangapill.com/manga/12/one-piece");
        assertEquals(2, chapters.size());
        assertEquals(999.0, chapters.get(0).number());
    }

    @Test
    void pagesComeFromPictureTags() {
        var adapter = new MangaPillAdapter(http("", "", """
                <picture><img data-src="https://cdn/p1.jpg"/></picture>
                <picture><img data-src="https://cdn/p2.jpg"/></picture>
                <img src="https://cdn/logo.png"/>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-mangapill", "https://mangapill.com/chapters/100-1000-one-piece");
        assertEquals(2, pages.size());
        assertEquals("https://cdn/p1.jpg", pages.get(0).url());
    }

    @Test
    void emptyChapterIsNotFound() {
        var adapter = new MangaPillAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class,
                () -> adapter.pages("madox-mangapill", "https://mangapill.com/chapters/100-1000-one-piece"));
    }
}
