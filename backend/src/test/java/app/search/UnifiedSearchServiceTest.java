package app.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import app.common.exceptions.UpstreamFailedException;
import app.metadata.MetadataProvider;
import app.source.Page;
import app.source.Source;
import app.source.SourceRegistry;
import org.junit.jupiter.api.Test;

class UnifiedSearchServiceTest {

    private static SourceRegistry registryWith(SourceRegistry.SourceInfo... infos) {
        SourceRegistry registry = mock(SourceRegistry.class);
        when(registry.all()).thenReturn(List.of(infos));
        return registry;
    }

    private static MetadataProvider anilist(Page<MetadataProvider.MediaSummary> result) {
        MetadataProvider provider = mock(MetadataProvider.class);
        when(provider.search(anyString(), anyInt())).thenReturn(result);
        return provider;
    }

    @Test
    void fanOutGroupsResultsFromEverySourceAndAniList() {
        SourceRegistry registry = registryWith(
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null));
        Source local = mock(Source.class);
        when(local.search("one piece", 0, 20)).thenReturn(new Page<>(
                List.of(new Source.WorkSummary("1", "One Piece", "/c.png")), 0, 20, 1));
        when(registry.get("local")).thenReturn(local);
        MetadataProvider metadata = anilist(new Page<>(List.of(
                new MetadataProvider.MediaSummary(30002L, "One Piece", "/a.png", false)), 0, 25, 1));

        UnifiedSearchService.SearchResponse response =
                new UnifiedSearchService(registry, metadata, 1000).search("one piece", 0, 20);

        assertEquals(2, response.groups().size());
        UnifiedSearchService.SearchGroup localGroup = response.groups().get(0);
        assertEquals("local", localGroup.sourceId());
        assertEquals("source", localGroup.kind());
        assertEquals("One Piece", localGroup.items().get(0).title());
        assertEquals(1, localGroup.items().size());
        UnifiedSearchService.SearchGroup metaGroup = response.groups().get(1);
        assertEquals("anilist", metaGroup.sourceId());
        assertEquals("metadata", metaGroup.kind());
        assertEquals("30002", metaGroup.items().get(0).id());
        assertEquals(false, metaGroup.items().get(0).isAdult());
        assertTrue(response.errors().isEmpty());
    }

    @Test
    void failingSourceIsReportedInErrorsWithoutFailingOthers() {
        SourceRegistry registry = registryWith(
                new SourceRegistry.SourceInfo("broken", "Broken", "remote", true, null, null),
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null));
        Source broken = mock(Source.class);
        when(broken.search(anyString(), anyInt(), anyInt()))
                .thenThrow(new UpstreamFailedException("upstream exploded"));
        when(registry.get("broken")).thenReturn(broken);
        Source local = mock(Source.class);
        when(local.search("q", 0, 20)).thenReturn(new Page<>(
                List.of(new Source.WorkSummary("1", "Hit", null)), 0, 20, 1));
        when(registry.get("local")).thenReturn(local);
        MetadataProvider metadata = anilist(new Page<>(List.of(), 0, 25, 0));

        UnifiedSearchService.SearchResponse response =
                new UnifiedSearchService(registry, metadata, 1000).search("q", 0, 20);

        assertEquals(2, response.groups().size());
        assertEquals(1, response.errors().size());
        UnifiedSearchService.SourceError error = response.errors().get(0);
        assertEquals("broken", error.sourceId());
        assertEquals(502, error.error().getStatus());
        assertEquals("upstream exploded", error.error().getDetail());
        assertEquals("https://manga.reader/problem/upstream-failed", error.error().getType().toString());
    }

    @Test
    void slowSourceTimesOutAndOthersStillReturn() throws Exception {
        SourceRegistry registry = registryWith(
                new SourceRegistry.SourceInfo("slow", "Slow", "remote", true, null, null),
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null));
        Source slow = mock(Source.class);
        when(slow.search(anyString(), anyInt(), anyInt())).thenAnswer(inv -> {
            Thread.sleep(10_000);
            return new Page<Source.WorkSummary>(List.of(), 0, 20, 0);
        });
        when(registry.get("slow")).thenReturn(slow);
        Source local = mock(Source.class);
        when(local.search("q", 0, 20)).thenReturn(new Page<>(
                List.of(new Source.WorkSummary("1", "Hit", null)), 0, 20, 1));
        when(registry.get("local")).thenReturn(local);
        MetadataProvider metadata = anilist(new Page<>(List.of(), 0, 25, 0));

        UnifiedSearchService.SearchResponse response =
                new UnifiedSearchService(registry, metadata, 100).search("q", 0, 20);

        assertEquals(2, response.groups().size());
        assertEquals(1, response.errors().size());
        assertEquals("slow", response.errors().get(0).sourceId());
        assertEquals(504, response.errors().get(0).error().getStatus());
        assertTrue(response.errors().get(0).error().getDetail().contains("100 ms"));
    }

    @Test
    void sourcesWithoutAnAdapterAreSkippedWithoutAnErrorEntry() {
        SourceRegistry registry = registryWith(
                new SourceRegistry.SourceInfo("5610655855358487221", "Tachiyomi Row", "tachiyomi",
                        true, null, null),
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null));
        when(registry.get("5610655855358487221"))
                .thenThrow(new app.common.exceptions.NotFoundException("No adapter for source type: tachiyomi"));
        Source local = mock(Source.class);
        when(local.search("q", 0, 20)).thenReturn(new Page<Source.WorkSummary>(List.of(), 0, 20, 0));
        when(registry.get("local")).thenReturn(local);
        MetadataProvider metadata = anilist(new Page<>(List.of(), 0, 25, 0));

        UnifiedSearchService.SearchResponse response =
                new UnifiedSearchService(registry, metadata, 1000).search("q", 0, 20);

        assertEquals(2, response.groups().size());
        assertTrue(response.errors().isEmpty());
        assertTrue(response.groups().stream().noneMatch(g -> g.sourceId().equals("5610655855358487221")));
    }

    @Test
    void anilistFailureIsReportedInErrors() {
        SourceRegistry registry = registryWith(
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null));
        Source local = mock(Source.class);
        when(local.search("q", 0, 20)).thenReturn(new Page<Source.WorkSummary>(List.of(), 0, 20, 0));
        when(registry.get("local")).thenReturn(local);
        MetadataProvider metadata = mock(MetadataProvider.class);
        when(metadata.search(anyString(), anyInt()))
                .thenThrow(new app.common.exceptions.RateLimitedException("slow down"));

        UnifiedSearchService.SearchResponse response =
                new UnifiedSearchService(registry, metadata, 1000).search("q", 0, 20);

        assertEquals(1, response.groups().size());
        assertEquals(1, response.errors().size());
        assertEquals("anilist", response.errors().get(0).sourceId());
        assertEquals(429, response.errors().get(0).error().getStatus());
    }
}
