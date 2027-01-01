package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MangaBuddyAdapterTest {

    private static final String SERIES = "https://comizy.io/series/one-piece";
    private static final String CHAPTER = "https://comizy.io/series/one-piece/chapter-1";

    private static String nextData(String pageProps) {
        return "<script id=\"__NEXT_DATA__\" type=\"application/json\">{\"props\":{\"pageProps\":"
                + pageProps + "}}</script>";
    }

    private static IndexHttp http(String search, String series, String chapters, String chapter) {
        return url -> {
            String body;
            if (url.contains("/search")) {
                body = search;
            } else if (url.startsWith("https://api.comizy.io")) {
                body = chapters;
            } else if (url.contains("/chapter-")) {
                body = chapter;
            } else {
                body = series;
            }
            return body.getBytes(StandardCharsets.UTF_8);
        };
    }

    @Test
    void searchReadsSsrItems() {
        var adapter = new MangaBuddyAdapter(http(nextData("""
                {"ssrItems":[{"name":"One Piece","url":"/series/one-piece","cover":"https://cdn/op.jpg"},
                             {"name":"Adult","url":"/series/adult","isAdult":true}]}
                """), "", "", ""));
        Page<Source.WorkSummary> page = adapter.search("madox-mangabuddy", "one", 0, 10);
        assertEquals(1, page.content().size());
        assertEquals(SERIES, page.content().get(0).id());
        assertEquals("One Piece", page.content().get(0).title());
    }

    @Test
    void chaptersComeFromTheApi() {
        var adapter = new MangaBuddyAdapter(http("", nextData("""
                {"initialManga":{"id":"42","name":"One Piece","url":"/series/one-piece"}}
                """), """
                {"data":{"chapters":[{"name":"Chapter 2","slug":"chapter-2","url":"/series/one-piece/chapter-2"},
                                     {"name":"Chapter 1","slug":"chapter-1","url":"/series/one-piece/chapter-1"}]}}
                """, ""));
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-mangabuddy", SERIES);
        assertEquals(2, chapters.size());
        assertEquals(1.0, chapters.get(0).number());
        assertEquals(CHAPTER, chapters.get(0).id());
    }

    @Test
    void pagesComeFromTheChapterImages() {
        var adapter = new MangaBuddyAdapter(http("", "", "", nextData("""
                {"initialChapter":{"images":["https://cdn/1.jpg","https://cdn/2.jpg"]}}
                """)));
        List<Source.PageRef> pages = adapter.pages("madox-mangabuddy", CHAPTER);
        assertEquals(2, pages.size());
        assertEquals("https://cdn/2.jpg", pages.get(1).url());
    }

    @Test
    void missingPagesAreNotFound() {
        var adapter = new MangaBuddyAdapter(http("", "", "", "<html></html>"));
        assertThrows(NotFoundException.class, () -> adapter.pages("madox-mangabuddy", CHAPTER));
    }
}
