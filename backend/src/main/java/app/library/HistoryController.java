package app.library;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.common.exceptions.NotFoundException;
import app.source.ChapterRepository;
import app.source.Page;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read history, newest first. Rows are written when a chapter is completed. */
@RestController
public class HistoryController {

    public record HistoryView(Long id, Long workId, String sourceId, String workTitle,
                              Long chapterId, Double chapterNumber, String chapterTitle,
                              Instant readAt) {}

    private final HistoryRepository history;
    private final WorkRepository works;
    private final ChapterRepository chapters;

    public HistoryController(HistoryRepository history, WorkRepository works, ChapterRepository chapters) {
        this.history = history;
        this.works = works;
        this.chapters = chapters;
    }

    @GetMapping("/history")
    public Page<HistoryView> list(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
                                  @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be nonnegative and size must be 1..50");
        }
        var result = history.findAllByOrderByReadAtDesc(PageRequest.of(page, size));
        Map<Long, WorkEntity> workMap = new HashMap<>();
        works.findAllById(result.getContent().stream().map(HistoryEntity::getWorkId).toList())
                .forEach(w -> workMap.put(w.getId(), w));
        Map<Long, ChapterEntity> chapterMap = new HashMap<>();
        chapters.findAllById(result.getContent().stream().map(HistoryEntity::getChapterId).toList())
                .forEach(c -> chapterMap.put(c.getId(), c));
        List<HistoryView> content = result.getContent().stream().map(h -> {
            WorkEntity work = workMap.get(h.getWorkId());
            ChapterEntity chapter = chapterMap.get(h.getChapterId());
            return new HistoryView(h.getId(), h.getWorkId(), work == null ? null : work.getSourceId(),
                    work == null ? null : work.getTitle(), h.getChapterId(),
                    chapter == null ? null : chapter.getNumber(),
                    chapter == null ? null : chapter.getTitle(), h.getReadAt());
        }).toList();
        return new Page<>(content, page, size, result.getTotalElements());
    }

    @DeleteMapping("/history/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        if (!history.existsById(id)) {
            throw new NotFoundException("Unknown history entry: " + id);
        }
        history.deleteById(id);
    }
}
