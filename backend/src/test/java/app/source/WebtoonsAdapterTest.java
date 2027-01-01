package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebtoonsAdapterTest {

    private static final String SERIES = "https://www.webtoons.com/en/fantasy/x/list?title_no=1";
    private static final String VIEWER = "https://www.webtoons.com/en/fantasy/x/ep-1/viewer?title_no=1&episode_no=1";

    private static IndexHttp http(String search, String list, String viewer) {
        return url -> (url.contains("/search") || url.contains("/originals") ? search
                : url.contains("episode_no=") ? viewer
                : list).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsTitleCards() {
        var adapter = new WebtoonsAdapter(http("""
                <a href="https://www.webtoons.com/en/fantasy/x/list?title_no=1">
                  <span class="subj">Tower of God</span>
                  <img src="https://cdn/tog.jpg"/>
                </a>
                <a href="https://www.webtoons.com/en/challenge/y/list?title_no=2"><span class="subj">Challenge</span></a>
                """, "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-webtoons", "tower", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals("Tower of God", page.content().get(0).title());
        assertEquals("https://cdn/tog.jpg", page.content().get(0).coverUrl());
    }

    @Test
    void chaptersComeFromEpisodeLinks() {
        var adapter = new WebtoonsAdapter(http("", """
                <a href="/en/fantasy/x/ep-2/viewer?title_no=1&episode_no=2">Episode 2</a>
                <a href="/en/fantasy/x/ep-1/viewer?title_no=1&episode_no=1">Episode 1</a>
                <a href="/en/fantasy/x/list?title_no=1">List</a>
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-webtoons", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals("https://www.webtoons.com/en/fantasy/x/ep-1/viewer?title_no=1&episode_no=1", chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheImageList() {
        var adapter = new WebtoonsAdapter(http("", "", """
                <div id="_imageList">
                  <img src="https://cdn/1.jpg"/><img data-src="https://cdn/2.jpg"/>
                  <img src="https://cdn/logo.png"/>
                </div>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-webtoons", VIEWER);
        assertEquals(3, pages.size());
        assertEquals("https://cdn/2.jpg", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new WebtoonsAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-webtoons", VIEWER));
    }
}
