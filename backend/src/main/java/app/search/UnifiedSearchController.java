package app.search;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Unified search: GET /search?q=&page=&size= — grouped results from every
 * source plus AniList, with per-source failures in {@code errors[]}. Always
 * 200 when the query itself is valid, even if every upstream fails.
 */
@RestController
public class UnifiedSearchController {

    private final UnifiedSearchService service;

    public UnifiedSearchController(UnifiedSearchService service) {
        this.service = service;
    }

    @GetMapping("/search")
    public UnifiedSearchService.SearchResponse search(@RequestParam(required = false, defaultValue = "") String q,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        if (q.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q must not be blank");
        }
        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be nonnegative and size must be 1..50");
        }
        return service.search(q.trim(), page, size);
    }
}
