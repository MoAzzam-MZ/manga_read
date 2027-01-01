package app.source;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TeamXAdapterTest {

    private static IndexHttp http(String search, String series, String chapter) {
        return url -> (url.contains("/ajax/search") ? search
                : url.contains("/series/") && !url.contains("/chapter") && series != null ? series
                : chapter).getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchReadsTheAjaxCards() {
        var adapter = new TeamXAdapter(http("""
                <a href="https://olympustaff.com/series/team-one"><h4>Team One</h4><img src="https://cdn/u/1.jpg"/></a>
                """, null, ""));
        Page<Source.WorkSummary> page = adapter.search("madox-teamx", "team", 0, 10);
        assertEquals("https://olympustaff.com/series/team-one", page.content().get(0).id());
        assertEquals("Team One", page.content().get(0).title());
    }

    @Test
    void chaptersFollowThePagedSeriesPage() {
        IndexHttp http = url -> (url.contains("?page=1")
                ? "<a href=\"https://olympustaff.com/series/team-one/1\">1</a>"
                : "<a href=\"https://olympustaff.com/series/team-one/2\">2</a>")
                .getBytes(StandardCharsets.UTF_8);
        var adapter = new TeamXAdapter(http);
        List<Source.ChapterSummary> chapters = adapter.chapters("madox-teamx", "https://olympustaff.com/series/team-one");
        assertEquals(List.of(1.0, 2.0), chapters.stream().map(Source.ChapterSummary::number).toList());
    }

    @Test
    void pagesComeFromTheCdnUploads() {
        var adapter = new TeamXAdapter(http("", null, """
                <img src="https://cdn.olympustaff.com/uploads/my page/1.jpg"/>
                <img src="https://cdn.olympustaff.com/uploads/my page/2.jpg"/>
                <img src="https://olympustaff.com/logo.png"/>
                """));
        List<Source.PageRef> pages = adapter.pages("madox-teamx", "https://olympustaff.com/series/team-one/1");
        assertEquals(2, pages.size());
        assertEquals("https://cdn.olympustaff.com/uploads/my%20page/1.jpg", pages.get(0).url());
    }

    @Test
    void unknownWorkIsNotFound() {
        var adapter = new TeamXAdapter(http("", null, "<html></html>"));
        assertThrows(NotFoundException.class,
                () -> adapter.details("madox-teamx", "https://olympustaff.com/series/none"));
    }
}
