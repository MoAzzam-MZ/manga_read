package app.source;

import app.common.exceptions.NotFoundException;
import app.source.model.SyncRunEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Admin endpoints for the index sync:
 * <ul>
 *   <li>POST /admin/sync — trigger a sync, returns the sync run</li>
 *   <li>GET /admin/sync/{id} — sync run status</li>
 * </ul>
 */
@RestController
@RequestMapping("/admin")
public class SyncController {

    private final IndexFetcher fetcher;
    private final SyncRunRepository runs;

    public SyncController(IndexFetcher fetcher, SyncRunRepository runs) {
        this.fetcher = fetcher;
        this.runs = runs;
    }

    @PostMapping("/sync")
    public SyncRunResponse sync() {
        SyncRunEntity run = fetcher.sync();
        return toResponse(run);
    }

    @GetMapping("/sync/{id}")
    public SyncRunResponse status(@PathVariable Long id) {
        SyncRunEntity run = runs.findById(id)
                .orElseThrow(() -> new NotFoundException("Unknown sync run: " + id));
        return toResponse(run);
    }

    private SyncRunResponse toResponse(SyncRunEntity run) {
        String status = run.getError() != null ? "failed" : "completed";
        return new SyncRunResponse(run.getId(), run.getStartedAt(), run.getFinishedAt(),
                run.getSourcesAdded(), run.getSourcesRemoved(), run.getError(), status);
    }

    public record SyncRunResponse(Long id, Instant startedAt, Instant finishedAt,
                                  Integer sourcesAdded, Integer sourcesRemoved,
                                  String error, String status) {}
}
