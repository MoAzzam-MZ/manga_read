package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ThemesiaAdapterTest {

    private static IndexHttp http(String search, String series, String chapter) {
        return url -> (url.contains("?s=") ? search : url.contains("chapter") ? chapter : series)
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsTheMangaLinks() {
        var adapter = new ThemesiaAdapter(http("""
                <div class="bs"><a href="https://lavascans.com/manga/lava-one/"><img alt="Lava One" src="https://cdn/c.jpg"/></a></div>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-lava", "lava", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals("https://lavascans.com/manga/lava-one/", page.content().get(0).id());
        assertEquals("Lava One", page.content().get(0).title());
    }

    @Test
    void chaptersAreReadFromTheSeriesPage() {
        var adapter = new ThemesiaAdapter(http("", """
                <div id="chapterlist">
                  <a href="https://lavascans.com/lava-one-chapter-1/">first</a>
                  <a href="https://lavascans.com/lava-one-chapter-2/">second</a>
                </div>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-lava", "https://lavascans.com/manga/lava-one/");
        assertEquals(2, chapters.size());
        assertEquals(2.0, chapters.get(1).number());
    }

    @Test
    void pagesComeFromTsReader() {
        var adapter = new ThemesiaAdapter(http("", "", """
                <script>ts_reader.run({"sources":[{"images":["https://cdn/1.jpg","https://cdn/2.jpg"]}]});</script>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-lava", "https://lavascans.com/lava-one-chapter-1/");
        assertEquals(2, pages.size());
        assertEquals("https://cdn/2.jpg", pages.get(1).url());
    }

    @Test
    void emptyChapterIsNotFound() {
        var adapter = new ThemesiaAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class,
                () -> adapter.pages("madox-lava", "https://lavascans.com/lava-one-chapter-1/"));
    }
}
