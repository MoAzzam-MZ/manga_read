package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MadaraAdapterTest {

    private static IndexHttp http(String search, String chapters, String chapterPage) {
        return new IndexHttp() {
            @Override
            public byte[] get(String url) {
                if (url.contains("?s=")) {
                    return search.getBytes(StandardCharsets.UTF_8);
                }
                return chapterPage.getBytes(StandardCharsets.UTF_8);
            }

            @Override
            public byte[] post(String url, String body) {
                return chapters.getBytes(StandardCharsets.UTF_8);
            }
        };
    }

    @Test
    void searchReadsTitleUrlAndCover() {
        var adapter = new MadaraAdapter(http("""
                <div class="c-tabs-item__content">
                  <div class="post-title"><a href="https://3asq.online/manga/solo-leveling/" title="Solo Leveling">x</a></div>
                  <img data-src="https://cdn.3asq.online/uploads/cover.jpg"/>
                </div>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-3asq", "solo", 0, 10);
        assertEquals(1, page.total());
        assertEquals("https://3asq.online/manga/solo-leveling/", page.content().get(0).id());
        assertEquals("Solo Leveling", page.content().get(0).title());
        assertEquals("https://cdn.3asq.online/uploads/cover.jpg", page.content().get(0).coverUrl());
    }

    @Test
    void chaptersComeFromTheAjaxEndpoint() {
        var adapter = new MadaraAdapter(http("", """
                <ul>
                  <li class="wp-manga-chapter"><a href="https://3asq.online/manga/x/2/">الفصل 2</a></li>
                  <li class="wp-manga-chapter"><a href="https://3asq.online/manga/x/1/">الفصل 1</a></li>
                </ul>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-3asq", "https://3asq.online/manga/x/");
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals("https://3asq.online/manga/x/1/", chapters.get(0).id());
    }

    @Test
    void pagesSkipLazyPlaceholdersAndJunk() {
        var adapter = new MadaraAdapter(http("", "", """
                <div class="reading-content">
                  <img class="wp-manga-chapter-img" data-src="https://cdn.3asq.online/pages/1.jpg"/>
                  <img class="wp-manga-chapter-img" data-src="https://cdn.3asq.online/pages/2.jpg"/>
                  <img src="https://cdn.3asq.online/logo.png"/>
                </div>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-3asq", "https://3asq.online/manga/x/1/");
        assertEquals(2, pages.size());
        assertEquals("https://cdn.3asq.online/pages/1.jpg", pages.get(0).url());
        assertEquals(1, pages.get(1).index());
    }

    @Test
    void unknownSourceAndEmptyPagesAreClean() {
        var adapter = new MadaraAdapter(http("", "", ""));
        assertThrows(NotFoundException.class, () -> adapter.search("nope", "x", 0, 10));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-3asq", "https://3asq.online/manga/x/1/"));
    }
}
