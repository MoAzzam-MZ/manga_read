package app.source;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import app.common.exceptions.NotFoundException;

class MangaDexAdapterTest {

    private static MangaDexAdapter adapterReturning(String body) {
        Function<String, String> fixed = url -> body;
        IndexHttp http = url -> fixed.apply(url).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return new MangaDexAdapter(http);
    }

    @Test
    void searchReadsTitleAndCover() {
        var adapter = adapterReturning("""
                {"total":1,"data":[{"id":"abc-1","type":"manga",
                  "attributes":{"title":{"en":"Solo Leveling"}},
                  "relationships":[{"type":"cover_art","attributes":{"fileName":"cover.jpg"}}]}]}
                """);
        Page<Source.WorkSummary> page = adapter.search("madox-mangadex", "solo", 0, 10);
        assertEquals(1, page.total());
        assertEquals("abc-1", page.content().get(0).id());
        assertEquals("Solo Leveling", page.content().get(0).title());
        assertEquals("https://uploads.mangadex.org/covers/abc-1/cover.jpg.512.jpg",
                page.content().get(0).coverUrl());
    }

    @Test
    void chaptersSkipUnnumberedEntries() {
        var adapter = adapterReturning("""
                {"data":[{"id":"ch-1","attributes":{"chapter":"1","title":null}},
                         {"id":"ch-2","attributes":{"chapter":"Oneshot","title":"x"}},
                         {"id":"ch-3","attributes":{"chapter":"2.5","title":"Extra"}}]}
                """);
        List<Source.ChapterSummary> out = adapter.chapters("madox-mangadex", "w-1");
        assertEquals(2, out.size());
        assertEquals("ch-1", out.get(0).id());
        assertEquals(1.0, out.get(0).number());
        assertEquals("Chapter 1.0", out.get(0).title());
        assertEquals("Extra", out.get(1).title());
    }

    @Test
    void chaptersFollowTheFeedPastOnePage() {
        IndexHttp http = url -> (url.contains("offset=1")
                ? "{\"total\":2,\"data\":[{\"id\":\"ch-2\",\"attributes\":{\"chapter\":\"2\",\"title\":null}}]}"
                : "{\"total\":2,\"data\":[{\"id\":\"ch-1\",\"attributes\":{\"chapter\":\"1\",\"title\":null}}]}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        List<Source.ChapterSummary> out = new MangaDexAdapter(http).chapters("madox-mangadex", "w-1");
        assertEquals(List.of("ch-1", "ch-2"), out.stream().map(Source.ChapterSummary::id).toList());
    }

    @Test
    void pagesComeFromAtHomeHost() {
        var adapter = adapterReturning("""
                {"baseUrl":"https://at-home","chapter":{"hash":"h","data":["p1.png","p2.png"]}}
                """);
        List<Source.PageRef> pages = adapter.pages("madox-mangadex", "ch-1");
        assertEquals("https://at-home/data/h/p2.png", pages.get(1).url());
        assertEquals(1, pages.get(1).index());
    }

    @Test
    void pageBytesOutOfRangeIsNotFound() {
        var empty = adapterReturning("""
                {"baseUrl":"https://at-home","chapter":{"hash":"h","data":[]}}
                """);
        assertThrows(NotFoundException.class, () -> empty.pageBytes("madox-mangadex", "ch-1", 0));
    }
}
