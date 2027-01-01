package app.progress;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.common.exceptions.NotFoundException;
import app.library.LibraryService;
import app.source.ChapterRepository;
import app.source.SourceRegistry;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reading progress.
 * <ul>
 *   <li>GET /progress/{sourceId}/{workId} — per-chapter map for a work</li>
 *   <li>PUT /progress/{sourceId}/{chapterId} — upsert {pageIndex, completed}</li>
 *   <li>GET /progress/{sourceId}/chapter/{chapterId} — single chapter + its workId,
 *       so the reader can resume without already knowing the work</li>
 * </ul>
 */
@RestController
@RequestMapping("/progress")
public class ProgressController {

    public record SaveProgress(Integer pageIndex, Boolean completed) {}

    public record ChapterProgress(Long chapterId, Integer pageIndex, Boolean completed) {}

    public record ChapterProgressWithWork(Long chapterId, Long workId, Integer pageIndex, Boolean completed) {}

    private final ProgressRepository progress;
    private final ChapterRepository chapters;
    private final WorkRepository works;
    private final SourceRegistry registry;
    private final LibraryService library;

    public ProgressController(ProgressRepository progress, ChapterRepository chapters,
                              WorkRepository works, SourceRegistry registry,
                              LibraryService library) {
        this.progress = progress;
        this.chapters = chapters;
        this.works = works;
        this.registry = registry;
        this.library = library;
    }

    @GetMapping("/{sourceId}/{workId}")
    public Map<String, ChapterProgress> forWork(@PathVariable String sourceId, @PathVariable Long workId) {
        WorkEntity work = work(sourceId, workId);
        List<Long> ids = chapters.findByWorkIdOrderByNumberAsc(work.getId()).stream()
                .map(ChapterEntity::getId).toList();
        Map<String, ChapterProgress> out = new LinkedHashMap<>();
        Map<Long, ProgressEntity> byChapter = new HashMap<>();
        if (!ids.isEmpty()) {
            progress.findByChapterIdIn(ids).forEach(p -> byChapter.put(p.getChapterId(), p));
        }
        for (Long id : ids) {
            ProgressEntity p = byChapter.get(id);
            out.put(String.valueOf(id), p == null
                    ? new ChapterProgress(id, 0, false)
                    : new ChapterProgress(id, p.getPageIndex(), p.getCompleted()));
        }
        return out;
    }

    @GetMapping("/chapter/{chapterId}")
    public ChapterProgressWithWork forChapter(@PathVariable Long chapterId,
                                              @org.springframework.web.bind.annotation.RequestParam String sourceId) {
        ChapterEntity chapter = chapterOf(sourceId, chapterId);
        ProgressEntity p = progress.findByChapterId(chapterId).orElse(null);
        return new ChapterProgressWithWork(chapterId, chapter.getWorkId(),
                p == null ? 0 : p.getPageIndex(), p != null && p.getCompleted());
    }

    @PutMapping("/{sourceId}/{chapterId}")
    public ChapterProgress save(@PathVariable String sourceId, @PathVariable Long chapterId,
                                @RequestBody SaveProgress body) {
        if (body == null || body.pageIndex() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pageIndex is required");
        }
        ChapterEntity chapter = chapterOf(sourceId, chapterId);
        int count = registry.get(sourceId).pages(String.valueOf(chapterId)).size();
        if (body.pageIndex() < 0 || body.pageIndex() >= count) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "pageIndex must be within 0.." + (count - 1));
        }
        ProgressEntity entity = progress.findByChapterId(chapterId).orElseGet(() -> {
            ProgressEntity created = new ProgressEntity();
            created.setChapterId(chapterId);
            return created;
        });
        boolean wasCompleted = Boolean.TRUE.equals(entity.getCompleted());
        entity.setPageIndex(body.pageIndex());
        entity.setCompleted(Boolean.TRUE.equals(body.completed()));
        entity.setUpdatedAt(Instant.now());
        ProgressEntity saved = progress.save(entity);
        if (saved.getCompleted() && !wasCompleted) {
            // history + chapters_read only count a fresh completion, not repeated saves
            library.onChapterCompleted(chapter);
        }
        return new ChapterProgress(saved.getChapterId(), saved.getPageIndex(), saved.getCompleted());
    }

    private WorkEntity work(String sourceId, Long workId) {
        return works.findById(workId)
                .filter(w -> sourceId.equals(w.getSourceId()))
                .orElseThrow(() -> new NotFoundException("Unknown work: " + workId));
    }

    private ChapterEntity chapterOf(String sourceId, Long chapterId) {
        ChapterEntity chapter = chapters.findById(chapterId)
                .orElseThrow(() -> new NotFoundException("Unknown chapter: " + chapterId));
        work(sourceId, chapter.getWorkId());
        return chapter;
    }
}
