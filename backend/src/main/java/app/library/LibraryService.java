package app.library;

import java.time.Instant;
import java.util.Optional;

import app.common.exceptions.NotFoundException;
import app.source.Source;
import app.source.SourceRegistry;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared library logic. A library entry points at a row in {@code works}; remote
 * sources don't persist works, so adding one to the library upserts the row from
 * the adapter's details first and the DB id becomes the library's workId.
 */
@Service
public class LibraryService {

    private final WorkRepository works;
    private final SourceRegistry registry;
    private final LibraryEntryRepository entries;
    private final HistoryRepository history;

    public LibraryService(WorkRepository works, SourceRegistry registry,
                          LibraryEntryRepository entries, HistoryRepository history) {
        this.works = works;
        this.registry = registry;
        this.entries = entries;
        this.history = history;
    }

    /**
     * Resolves a source work reference to a works row. Accepts either an existing
     * DB id (local source, previously added works) or the source's own work id as
     * returned by search; the latter is persisted from adapter details on first use.
     */
    public WorkEntity resolveWork(String sourceId, String workRef) {
        Optional<Long> numeric = asLong(workRef);
        if (numeric.isPresent()) {
            Optional<WorkEntity> byId = works.findById(numeric.get());
            if (byId.isPresent()) {
                if (!sourceId.equals(byId.get().getSourceId())) {
                    throw new NotFoundException("Work " + workRef + " belongs to source " + byId.get().getSourceId());
                }
                return byId.get();
            }
        }
        Optional<WorkEntity> byExternal = works.findBySourceIdAndExternalId(sourceId, workRef);
        if (byExternal.isPresent()) {
            return byExternal.get();
        }
        Source.WorkDetails details = registry.get(sourceId).details(workRef);
        WorkEntity work = new WorkEntity();
        work.setSourceId(sourceId);
        work.setExternalId(details.id() != null ? details.id() : workRef);
        work.setTitle(details.title() != null ? details.title() : workRef);
        work.setCoverUrl(details.coverUrl());
        return works.save(work);
    }

    /**
     * Records a finished chapter: upserts its history row and bumps read_at to now.
     * A chapter that already has a history row was counted before (a repeat save, or
     * completed -> not-completed -> completed), so only the first completion bumps
     * chapters_read.
     */
    @Transactional
    public void onChapterCompleted(ChapterEntity chapter) {
        Optional<HistoryEntity> recorded = history.findByChapterId(chapter.getId());
        HistoryEntity entry = recorded.orElseGet(() -> {
            HistoryEntity created = new HistoryEntity();
            created.setChapterId(chapter.getId());
            return created;
        });
        entry.setWorkId(chapter.getWorkId());
        entry.setReadAt(Instant.now());
        history.save(entry);
        if (recorded.isEmpty()) {
            entries.incrementChaptersRead(chapter.getWorkId());
        }
    }

    private static Optional<Long> asLong(String value) {
        try {
            return Optional.of(Long.valueOf(value));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }
}
