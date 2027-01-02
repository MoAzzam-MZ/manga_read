package app.metadata;

import app.source.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * AniList metadata lookups.
 * <ul>
 *   <li>GET /metadata/search?q=&page=</li>
 *   <li>GET /metadata/{anilistId}</li>
 * </ul>
 * One page per request and a bounded page index: no bulk harvesting.
 */
@RestController
public class MetadataController {

    /** pages 0..20 = 21 pages x 25 per page = the most this API will ever walk. */
    static final int MAX_PAGE = 20;

    private final MetadataProvider provider;

    public MetadataController(MetadataProvider provider) {
        this.provider = provider;
    }

    @GetMapping("/metadata/search")
    public Page<MetadataProvider.MediaSummary> search(@RequestParam String q,
                                                      @RequestParam(defaultValue = "0") int page) {
        if (q.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q must not be blank");
        }
        if (page < 0 || page > MAX_PAGE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be 0.." + MAX_PAGE);
        }
        return provider.search(q.trim(), page);
    }

    @GetMapping("/metadata/{anilistId}")
    public MetadataProvider.MediaDetails media(@PathVariable long anilistId) {
        return provider.byId(anilistId);
    }
}
