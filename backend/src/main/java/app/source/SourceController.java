package app.source;

import app.common.exceptions.NotFoundException;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * Source access endpoints. All routes go through {@link SourceRegistry}, so the
 * controller never touches a source implementation directly -- adding a source
 * (new bean or new catalog row) requires no controller change.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>GET /sources — list sources (?page=&size= for the paginated catalog,
 *       ?lang=&active= filters)</li>
 *   <li>GET /sources/{sourceId}/search?q=&page=&size=</li>
 *   <li>GET /works/{workId}</li>
 *   <li>GET /works/{workId}/chapters</li>
 *   <li>GET /chapters/{chapterId}/pages</li>
 *   <li>GET /chapters/{chapterId}/pages/{index} — image bytes + ETag</li>
 * </ul>
 */
@RestController
@RequestMapping("/sources")
public class SourceController {

    private final SourceRegistry registry;
    private final WorkRepository works;
    private final ChapterRepository chapters;

    public SourceController(SourceRegistry registry, WorkRepository works,
                            ChapterRepository chapters) {
        this.registry = registry;
        this.works = works;
        this.chapters = chapters;
    }

    @GetMapping
    public Object list(@RequestParam(required = false) Integer page,
                       @RequestParam(required = false) Integer size,
                       @RequestParam(required = false) String lang,
                       @RequestParam(required = false) Boolean active) {
        if (page != null || size != null) {
            int pageNumber = page != null ? page : 0;
            int pageSize = size != null ? size : 20;
            if (pageNumber < 0 || pageSize < 1 || pageSize > 100) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "page must be nonnegative and size must be 1..100");
            }
            return registry.catalog(pageNumber, pageSize, lang, active);
        }
        return registry.all();
    }

    @GetMapping("/{sourceId}/search")
    public Page<Source.WorkSummary> search(@PathVariable String sourceId,
                                           @RequestParam(required = false, defaultValue = "") String q,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return registry.get(sourceId).search(q, page, size);
    }

    @GetMapping("/{sourceId}/works/{workId}")
    public Source.WorkDetails detailsForSource(@PathVariable String sourceId, @PathVariable Long workId) {
        return registry.get(sourceId).details(String.valueOf(workId));
    }

    @GetMapping("/{sourceId}/works/{workId}/chapters")
    public List<Source.ChapterSummary> chaptersForSource(@PathVariable String sourceId,
                                                         @PathVariable Long workId) {
        return registry.get(sourceId).chapters(String.valueOf(workId));
    }

    @GetMapping("/{sourceId}/chapters/{chapterId}/pages")
    public List<Source.PageRef> pagesForSource(@PathVariable String sourceId, @PathVariable Long chapterId) {
        return registry.get(sourceId).pages(String.valueOf(chapterId));
    }

    @GetMapping("/{sourceId}/chapters/{chapterId}/pages/{index}")
    public ResponseEntity<byte[]> pageForSource(@PathVariable String sourceId, @PathVariable Long chapterId,
                                                @PathVariable int index, HttpServletRequest request) {
        return pageResponse(registry.get(sourceId), chapterId, index, request);
    }

    @GetMapping("/works/{workId}")
    public Source.WorkDetails details(@PathVariable Long workId,
                                      @RequestParam(required = false) String sourceId) {
        Source source = sourceId != null ? registry.get(sourceId) : sourceOfWork(workId);
        return source.details(String.valueOf(workId));
    }

    @GetMapping("/works/{workId}/chapters")
    public List<Source.ChapterSummary> chapters(@PathVariable Long workId,
                                                @RequestParam(required = false) String sourceId) {
        Source source = sourceId != null ? registry.get(sourceId) : sourceOfWork(workId);
        return source.chapters(String.valueOf(workId));
    }

    @GetMapping("/chapters/{chapterId}/pages")
    public List<Source.PageRef> pages(@PathVariable Long chapterId,
                                      @RequestParam(required = false) String sourceId) {
        Source source = sourceId != null ? registry.get(sourceId) : sourceOfChapter(chapterId);
        return source.pages(String.valueOf(chapterId));
    }

    @GetMapping("/chapters/{chapterId}/pages/{index}")
    public ResponseEntity<byte[]> page(@PathVariable Long chapterId, @PathVariable int index,
                                       @RequestParam(required = false) String sourceId,
                                       HttpServletRequest request) {
        Source source = sourceId != null ? registry.get(sourceId) : sourceOfChapter(chapterId);
        return pageResponse(source, chapterId, index, request);
    }

    private ResponseEntity<byte[]> pageResponse(Source source, Long chapterId, int index,
                                                HttpServletRequest request) {
        byte[] bytes = source.pageBytes(String.valueOf(chapterId), index);
        String etag = "\"" + sha256(bytes) + "\"";
        if (etag.equals(request.getHeader(HttpHeaders.IF_NONE_MATCH))) {
            return ResponseEntity.status(304).header(HttpHeaders.ETAG, etag).build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.ETAG, etag)
                .contentType(MediaType.parseMediaType(contentTypeOf(bytes)))
                .body(bytes);
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private Source sourceOfWork(Long workId) {
        WorkEntity work = works.findById(workId)
                .orElseThrow(() -> new NotFoundException("Unknown work: " + workId));
        return registry.get(work.getSourceId());
    }

    private Source sourceOfChapter(Long chapterId) {
        ChapterEntity chapter = chapters.findById(chapterId)
                .orElseThrow(() -> new NotFoundException("Unknown chapter: " + chapterId));
        return sourceOfWork(chapter.getWorkId());
    }

    private static String contentTypeOf(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P'
                && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8
                && (bytes[2] & 0xff) == 0xff) {
            return "image/jpeg";
        }
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return "application/octet-stream";
    }
}
