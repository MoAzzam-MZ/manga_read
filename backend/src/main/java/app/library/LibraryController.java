package app.library;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.common.exceptions.DuplicateResourceException;
import app.common.exceptions.NotFoundException;
import app.progress.ProgressRepository;
import app.source.Page;
import app.source.WorkRepository;
import app.source.model.WorkEntity;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Library entries.
 * <ul>
 *   <li>GET /library?category=&sort=added|title&page=&size=</li>
 *   <li>POST /library {sourceId, workId} or {anilistId} — 409 when already there</li>
 *   <li>PATCH /library/{id} {status, categoryId} — a null categoryId clears it</li>
 *   <li>DELETE /library/{id}</li>
 *   <li>PUT /library/{id}/tracking {chaptersRead}</li>
 * </ul>
 */
@RestController
public class LibraryController {

    public record AddRequest(String sourceId, String workId, Long anilistId) {}

    public record TrackingRequest(Integer chaptersRead) {}

    private static final java.util.Set<String> STATUSES =
            java.util.Set.of("reading", "completed", "plan_to_read", "on_hold", "dropped");

    public record CategoryView(Long id, String name) {}

    public record LibraryEntryView(Long id, Long workId, String sourceId, String title, String coverUrl,
                                   Long anilistId, String status, CategoryView category,
                                   int chaptersRead, Instant addedAt) {}

    private final LibraryEntryRepository entries;
    private final CategoryRepository categories;
    private final WorkRepository works;
    private final LibraryService service;
    private final ProgressRepository progress;

    public LibraryController(LibraryEntryRepository entries, CategoryRepository categories,
                             WorkRepository works, LibraryService service, ProgressRepository progress) {
        this.entries = entries;
        this.categories = categories;
        this.works = works;
        this.service = service;
        this.progress = progress;
    }

    @GetMapping("/library")
    public Page<LibraryEntryView> list(@RequestParam(required = false) String category,
                                       @RequestParam(defaultValue = "added") String sort,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || page > 10_000 || size < 1 || size > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "page must be nonnegative and size must be 1..50");
        }
        List<LibraryEntryEntity> matched = new ArrayList<>(filterByCategory(entries.findAll(), category));
        Map<Long, WorkEntity> workMap = worksOf(matched);
        Map<Long, CategoryView> categoryMap = categories.findAll().stream()
                .collect(java.util.stream.Collectors.toMap(CategoryEntity::getId,
                        c -> new CategoryView(c.getId(), c.getName())));
        Comparator<LibraryEntryEntity> order = "title".equalsIgnoreCase(sort)
                ? Comparator.comparing(e -> workMap.containsKey(e.getWorkId())
                        ? workMap.get(e.getWorkId()).getTitle() : "", String.CASE_INSENSITIVE_ORDER)
                : Comparator.comparing(LibraryEntryEntity::getAddedAt).reversed()
                        .thenComparing(LibraryEntryEntity::getId, Comparator.reverseOrder());
        matched.sort(order);
        int from = Math.min(page * size, matched.size());
        int to = Math.min(from + size, matched.size());
        List<LibraryEntryView> content = new ArrayList<>();
        for (LibraryEntryEntity e : matched.subList(from, to)) {
            content.add(view(e, workMap.get(e.getWorkId()), categoryMap.get(e.getCategoryId())));
        }
        return new Page<>(content, page, size, matched.size());
    }

    @PostMapping("/library")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public LibraryEntryView add(@RequestBody AddRequest body) {
        if (body == null) {
            throw badRequest("body is required");
        }
        LibraryEntryEntity entry = new LibraryEntryEntity();
        if (body.anilistId() != null) {
            if (entries.findByAnilistId(body.anilistId()).isPresent()) {
                throw new DuplicateResourceException("AniList id " + body.anilistId() + " is already in the library");
            }
            entry.setAnilistId(body.anilistId());
        } else if (body.sourceId() != null && !body.sourceId().isBlank()
                && body.workId() != null && !body.workId().isBlank()) {
            WorkEntity work = service.resolveWork(body.sourceId(), body.workId());
            if (entries.findByWorkId(work.getId()).isPresent()) {
                throw new DuplicateResourceException("Work " + work.getId() + " is already in the library");
            }
            entry.setWorkId(work.getId());
        } else {
            throw badRequest("either anilistId or sourceId + workId is required");
        }
        entry.setStatus("reading");
        LibraryEntryEntity saved = entries.save(entry);
        return view(saved, saved.getWorkId() == null ? null : works.findById(saved.getWorkId()).orElse(null),
                saved.getCategoryId() == null ? null : categories.findById(saved.getCategoryId())
                        .map(c -> new CategoryView(c.getId(), c.getName())).orElse(null));
    }

    @PatchMapping("/library/{id}")
    @Transactional
    public LibraryEntryView update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        LibraryEntryEntity entry = entries.findById(id)
                .orElseThrow(() -> new NotFoundException("Unknown library entry: " + id));
        if (body.containsKey("status")) {
            Object status = body.get("status");
            if (!(status instanceof String text) || !STATUSES.contains(text)) {
                throw badRequest("status must be one of " + STATUSES);
            }
            entry.setStatus(text);
        }
        if (body.containsKey("categoryId")) {
            Object raw = body.get("categoryId");
            if (raw == null) {
                entry.setCategoryId(null);
            } else {
                Long categoryId = parseLong(raw, "categoryId");
                CategoryEntity category = categories.findById(categoryId)
                        .orElseThrow(() -> new NotFoundException("Unknown category: " + categoryId));
                entry.setCategoryId(category.getId());
            }
        }
        LibraryEntryEntity saved = entries.save(entry);
        return view(saved, saved.getWorkId() == null ? null : works.findById(saved.getWorkId()).orElse(null),
                saved.getCategoryId() == null ? null : categories.findById(saved.getCategoryId())
                        .map(c -> new CategoryView(c.getId(), c.getName())).orElse(null));
    }

    @DeleteMapping("/library/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        if (!entries.existsById(id)) {
            throw new NotFoundException("Unknown library entry: " + id);
        }
        entries.deleteById(id);
    }

    @PutMapping("/library/{id}/tracking")
    @Transactional
    public LibraryEntryView tracking(@PathVariable Long id, @RequestBody TrackingRequest body) {
        if (body == null || body.chaptersRead() == null || body.chaptersRead() < 0) {
            throw badRequest("chaptersRead must be a nonnegative integer");
        }
        LibraryEntryEntity entry = entries.findById(id)
                .orElseThrow(() -> new NotFoundException("Unknown library entry: " + id));
        entry.setChaptersRead(body.chaptersRead());
        LibraryEntryEntity saved = entries.save(entry);
        return view(saved, saved.getWorkId() == null ? null : works.findById(saved.getWorkId()).orElse(null),
                saved.getCategoryId() == null ? null : categories.findById(saved.getCategoryId())
                        .map(c -> new CategoryView(c.getId(), c.getName())).orElse(null));
    }

    private List<LibraryEntryEntity> filterByCategory(List<LibraryEntryEntity> all, String category) {
        if (category == null || category.isBlank()) {
            return all;
        }
        if ("none".equalsIgnoreCase(category) || "uncategorized".equalsIgnoreCase(category)) {
            return all.stream().filter(e -> e.getCategoryId() == null).toList();
        }
        Long id = null;
        try {
            id = Long.valueOf(category);
        } catch (NumberFormatException ignored) {
            // not an id — treated as a category name below
        }
        if (id == null) {
            id = categories.findByNameIgnoreCase(category).map(CategoryEntity::getId).orElse(null);
            if (id == null) {
                return List.of();
            }
        }
        Long wanted = id;
        return all.stream().filter(e -> wanted.equals(e.getCategoryId())).toList();
    }

    private Map<Long, WorkEntity> worksOf(List<LibraryEntryEntity> list) {
        Map<Long, WorkEntity> map = new HashMap<>();
        List<Long> ids = list.stream().map(LibraryEntryEntity::getWorkId).filter(java.util.Objects::nonNull).toList();
        works.findAllById(ids).forEach(w -> map.put(w.getId(), w));
        return map;
    }

    private LibraryEntryView view(LibraryEntryEntity e, WorkEntity work, CategoryView category) {
        return new LibraryEntryView(e.getId(), e.getWorkId(), work == null ? null : work.getSourceId(),
                work == null ? null : work.getTitle(), work == null ? null : work.getCoverUrl(),
                e.getAnilistId(), e.getStatus(), category, chaptersRead(e), e.getAddedAt());
    }

    /** Completed chapters counted from progress; the stored value is a fallback for untracked reading. */
    private int chaptersRead(LibraryEntryEntity e) {
        long tracked = e.getWorkId() == null ? 0 : progress.countCompletedForWork(e.getWorkId());
        return tracked > 0 ? (int) tracked : (e.getChaptersRead() == null ? 0 : e.getChaptersRead());
    }

    private static Long parseLong(Object raw, String field) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(raw));
        } catch (NumberFormatException ex) {
            throw badRequest(field + " must be a number");
        }
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
