package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AsuraAdapterTest {

    private static IndexHttp http(String browse, String series, String chapter) {
        return url -> (url.contains("/browse/") ? browse
                : url.contains("/chapter/") ? chapter
                : series).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsTheBrowseCards() {
        var adapter = new AsuraAdapter(http("""
                <div><a href="https://asurascans.com/comics/solo-level-1" title="Solo Level 1">
                <img src="https://cdn/c.jpg"/><h3>Solo Level 1</h3></a></div>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-asura", "solo", 0, 10);
        assertEquals("https://asurascans.com/comics/solo-level-1", page.content().get(0).id());
        assertEquals("Solo Level 1", page.content().get(0).title());
        assertEquals("https://cdn/c.jpg", page.content().get(0).coverUrl());
    }

    @Test
    void chaptersSkipPremiumLinks() {
        var adapter = new AsuraAdapter(http("", """
                <a href="https://asurascans.com/comics/solo/chapter/1">Chapter 1</a>
                <a href="https://asurascans.com/comics/solo/chapter/2" class="premium">Chapter 2</a>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-asura", "https://asurascans.com/comics/solo");
        assertEquals(1, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
    }

    @Test
    void pagesComeFromTheCdnPattern() {
        var adapter = new AsuraAdapter(http("", "", """
                <script>var x=["https://cdn.asurascans.com/asura-images/chapters/a/1.webp",
                "https://cdn.asurascans.com/asura-images/chapters/a/2.webp"];</script>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-asura", "https://asurascans.com/comics/solo/chapter/1");
        assertEquals(2, pages.size());
        assertEquals("https://cdn.asurascans.com/asura-images/chapters/a/2.webp", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new AsuraAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class,
                () -> adapter.pages("madox-asura", "https://asurascans.com/comics/solo/chapter/1"));
    }
}
