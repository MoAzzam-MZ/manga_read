package app.metadata;

import app.source.Page;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hits the real AniList API. Tagged "live", excluded from CI (surefire excludedGroups). */
@Tag("live")
class AniListLiveTest {

    private final AniListClient client = new AniListClient("https://graphql.anilist.co", 10_000, 500, 1);

    @Test
    void searchIncludesAdultTitlesFlaggedIsAdult() {
        Page<MetadataProvider.MediaSummary> page = client.search("teacher", 0);

        assertFalse(page.content().isEmpty());
        assertTrue(page.content().stream().anyMatch(MetadataProvider.MediaSummary::isAdult),
                "adult manga must appear in search results");
    }

    @Test
    void detailReturnsSanitizedDescriptionAndExternalLinks() {
        MetadataProvider.MediaDetails details = client.byId(30002L);

        assertNotNull(details.title());
        assertFalse(details.description() == null || details.description().isBlank());
        assertFalse(details.description().contains("<script"));
        assertFalse(details.externalLinks().isEmpty());
    }
}
