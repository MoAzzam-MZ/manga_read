package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FlameAdapterTest {

    private static final String SERIES = "https://flamecomics.xyz/series/12";
    private static final String CHAPTER = "https://flamecomics.xyz/series/12/tok1";

    private static String nextData(String pageProps) {
        return "<script id=\"__NEXT_DATA__\" type=\"application/json\">{\"props\":{\"pageProps\":"
                + pageProps + "}}</script>";
    }

    private static IndexHttp http(String browse, String series, String chapter) {
        return url -> {
            String body;
            if (url.endsWith("/browse")) {
                body = browse;
            } else if (url.equals(CHAPTER)) {
                body = chapter;
            } else {
                body = series;
            }
            return body.getBytes(StandardCharsets.UTF_8);
        };
    }

    @Test
    void searchFiltersTheCatalogue() {
        var adapter = new FlameAdapter(http(nextData("""
                {"series":[{"series_id":"12","title":"Solo Leveling","cover":"cover.jpg","altTitles":[]},
                           {"series_id":"13","title":"Other","cover":null,"altTitles":[]}]}
                """), "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-flame", "solo", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals(SERIES, page.content().get(0).id());
        assertEquals("https://cdn.flamecomics.xyz/uploads/images/series/12/cover.jpg",
                page.content().get(0).coverUrl());
    }

    @Test
    void chaptersComeFromTheNextData() {
        var adapter = new FlameAdapter(http("", nextData("""
                {"chapters":[{"chapter":2,"token":"tok2","chapter_title":"Two"},
                             {"chapter":1,"token":"tok1","chapter_title":"Start"}]}
                """), ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-flame", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals(CHAPTER, chapters.get(0).id());
        assertEquals("Start", chapters.get(0).title());
    }

    @Test
    void pagesAreBuiltFromTheCdn() {
        var adapter = new FlameAdapter(http("", "", nextData("""
                {"chapter":{"series_id":"12","token":"tok1","images":{"2":{"name":"2.webp"},"1":{"name":"1.webp"}}}}
                """)));
        List<Source.PageRef> pages = adapter.pages("madox-flame", CHAPTER);
        assertEquals(2, pages.size());
        assertEquals("https://cdn.flamecomics.xyz/uploads/images/series/12/tok1/1.webp", pages.get(0).url());
        assertEquals("https://cdn.flamecomics.xyz/uploads/images/series/12/tok1/2.webp", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new FlameAdapter(http("", "", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-flame", CHAPTER));
    }
}
