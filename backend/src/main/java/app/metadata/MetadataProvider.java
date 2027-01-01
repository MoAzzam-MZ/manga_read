package app.metadata;

import app.source.Page;

import java.util.List;

/**
 * Metadata lookup (titles, covers, descriptions, external links). Metadata only:
 * it never serves chapters or pages, so it is deliberately not a {@code Source}.
 */
public interface MetadataProvider {

    record ExternalLink(String site, String url, String type) {}

    record MediaSummary(long id, String title, String coverUrl, boolean isAdult) {}

    record MediaDetails(long id, String title, String description, String coverUrl, boolean isAdult,
                        List<String> genres, String status, Integer chapters, String siteUrl,
                        List<ExternalLink> externalLinks) {}

    Page<MediaSummary> search(String q, int page);

    MediaDetails byId(long anilistId);
}
