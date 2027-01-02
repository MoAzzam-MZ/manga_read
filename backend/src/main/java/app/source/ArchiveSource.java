package app.source;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;

/**
 * Internet Archive as a source. An item (identifier) is a work; each CBZ/PDF
 * file in it is a chapter; pages are the CBZ images or PDF pages in that file.
 *
 * <p>An item is only visible when BOTH hold:
 * <ol>
 *   <li>its {@code licenseurl} is a Creative Commons public-domain license, and</li>
 *   <li>its identifier, or one of its collections, is in the allowlist file
 *       (one entry per line; {@code collection:<name>} for collections; a
 *       missing or empty file allows nothing).</li>
 * </ol>
 * Hosts are fixed to archive.org and redirects are followed only within
 * {@code *.archive.org}. Downloaded files go to a size-capped cache directory
 * that evicts the least-recently-used file first.
 */
@Component
public class ArchiveSource implements Source {

    public static final String ID = "archive";

    private static final String UA = "manga-reader/0.1.0";
    private static final int MAX_ROWS = 50;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_JSON_BYTES = 10 * 1024 * 1024;

    private final WorkRepository works;
    private final ChapterRepository chapters;
    private final SourceProperties props;
    private final URI base;
    private final Path allowlistFile;
    private final Path cacheDir;
    private final long cacheBytes;
    private final long timeoutMs;
    private final long backoffMs;
    private final int maxRetries;
    private final HttpClient http;
    private final Cache<String, Object> cache = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(Duration.ofHours(1))
            .build();

    @Autowired
    public ArchiveSource(WorkRepository works, ChapterRepository chapters, SourceProperties props,
                         @Value("${manga.source.archive.base-url:https://archive.org}") String baseUrl,
                         @Value("${manga.source.archive.allowlist-file:archive-allowlist.txt}") String allowlistFile,
                         @Value("${manga.source.archive.cache-dir:archive-cache}") String cacheDir,
                         @Value("${manga.source.archive.cache-mb:1024}") long cacheMb,
                         @Value("${manga.source.archive.timeout-ms:10000}") long timeoutMs,
                         @Value("${manga.source.archive.backoff-ms:250}") long backoffMs,
                         @Value("${manga.source.archive.max-retries:2}") int maxRetries) {
        this(works, chapters, props, cacheMb * 1024L * 1024L, baseUrl, allowlistFile, cacheDir,
                timeoutMs, backoffMs, maxRetries);
    }

    ArchiveSource(WorkRepository works, ChapterRepository chapters, SourceProperties props, long cacheBytes,
                  String baseUrl, String allowlistFile, String cacheDir,
                  long timeoutMs, long backoffMs, int maxRetries) {
        this.works = works;
        this.chapters = chapters;
        this.props = props;
        this.base = URI.create(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl);
        this.allowlistFile = Path.of(allowlistFile);
        this.cacheDir = Path.of(cacheDir);
        this.cacheBytes = cacheBytes;
        this.timeoutMs = timeoutMs;
        this.backoffMs = backoffMs;
        this.maxRetries = maxRetries;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "Archive.org";
    }

    @Override
    public String type() {
        return "archive";
    }

    // ---- Source operations -------------------------------------------------

    @Override
    public Page<WorkSummary> search(String q, int page, int size) {
        int p = Math.max(0, page);
        int s = Math.min(Math.max(1, size), MAX_ROWS);
        String query = (q == null || q.isBlank() ? "" : q.trim() + " AND ") + "mediatype:texts";
        String key = "search:" + query + ":" + p + ":" + s;
        return cached(key, () -> fetchSearch(query, p, s));
    }

    @Override
    public WorkDetails details(String workId) {
        WorkEntity work = archiveWork(workId);
        Item item = allowedItem(work.getExternalId());
        return new WorkDetails(String.valueOf(work.getId()), ID, item.identifier(), item.title(),
                cover(item.identifier()));
    }

    @Override
    public List<ChapterSummary> chapters(String workId) {
        WorkEntity work = archiveWork(workId);
        Item item = allowedItem(work.getExternalId());
        List<ChapterSummary> out = new ArrayList<>();
        item.files().stream()
                .filter(f -> isComicFile(f.name()))
                .sorted(Comparator.comparing(ItemFile::name, LocalSource::naturalCompare))
                .forEach(f -> {
                    ChapterEntity entity = chapters.findByWorkIdAndExternalId(work.getId(), f.name())
                            .orElseGet(() -> {
                                ChapterEntity created = new ChapterEntity();
                                created.setWorkId(work.getId());
                                created.setExternalId(f.name());
                                created.setNumber((double) LocalSource.chapterNumber(f.name()).orElse(0));
                                created.setTitle(stripExtension(f.name()));
                                return chapters.save(created);
                            });
                    out.add(new ChapterSummary(String.valueOf(entity.getId()), String.valueOf(work.getId()),
                            entity.getNumber(), entity.getTitle()));
                });
        return out;
    }

    @Override
    public List<PageRef> pages(String chapterId) {
        ChapterEntity chapter = chapter(chapterId);
        WorkEntity work = archiveWork(String.valueOf(chapter.getWorkId()));
        allowedItem(work.getExternalId());
        return ComicFile.pages(cachedFile(work.getExternalId(), chapter.getExternalId()), chapterId, props);
    }

    @Override
    public byte[] pageBytes(String chapterId, int index) {
        ChapterEntity chapter = chapter(chapterId);
        WorkEntity work = archiveWork(String.valueOf(chapter.getWorkId()));
        allowedItem(work.getExternalId());
        return ComicFile.pageBytes(cachedFile(work.getExternalId(), chapter.getExternalId()), index, props);
    }

    @Override
    public PageRef openPage(String chapterId, int index) {
        List<PageRef> pages = pages(chapterId);
        if (index < 0 || index >= pages.size()) {
            throw new NotFoundException("Page " + index + " not found in chapter " + chapterId);
        }
        return pages.get(index);
    }

    // ---- Archive.org API ---------------------------------------------------

    private Page<WorkSummary> fetchSearch(String query, int page, int size) {
        String url = base + "/advancedsearch.php?q=" + enc(query)
                + "&fl[]=identifier&fl[]=title&fl[]=licenseurl&fl[]=collection"
                + "&rows=" + size + "&page=" + (page + 1) + "&output=json";
        JSONObject response = object(json(URI.create(url)).get("response"));
        List<WorkSummary> content = new ArrayList<>();
        if (response.get("docs") instanceof JSONArray docs) {
            for (Object o : docs) {
                if (!(o instanceof JSONObject doc)) {
                    continue;
                }
                String identifier = str(doc, "identifier");
                if (identifier == null || identifier.isBlank()) {
                    continue;
                }
                if (!allowed(str(doc, "licenseurl"), identifier, collections(doc.get("collection")))) {
                    continue;
                }
                String title = str(doc, "title", identifier);
                WorkEntity work = upsertWork(identifier, title);
                content.add(new WorkSummary(String.valueOf(work.getId()), title, cover(identifier)));
            }
        }
        // numFound counts pre-allowlist candidates, so report a page-bounded estimate like ComickAdapter.
        return new Page<>(content, page, size, (long) page * size + content.size() + (content.size() == size ? 1 : 0));
    }

    private Item item(String identifier) {
        return cached("item:" + identifier, () -> fetchItem(identifier));
    }

    private Item fetchItem(String identifier) {
        JSONObject root = json(URI.create(base + "/metadata/" + enc(identifier)));
        JSONObject meta = object(root.get("metadata"));
        if (meta.isEmpty()) {
            throw new NotFoundException("Unknown Archive.org item: " + identifier);
        }
        String id = str(meta, "identifier", identifier);
        List<ItemFile> files = new ArrayList<>();
        if (root.get("files") instanceof JSONArray arr) {
            for (Object o : arr) {
                if (o instanceof JSONObject f) {
                    String name = str(f, "name");
                    if (name != null && !name.isBlank()) {
                        files.add(new ItemFile(name, str(f, "format", "")));
                    }
                }
            }
        }
        return new Item(id, str(meta, "title", id), str(meta, "licenseurl"),
                collections(meta.get("collection")), files);
    }

    private Item allowedItem(String identifier) {
        Item item = item(identifier);
        if (!allowed(item.licenseUrl(), item.identifier(), item.collections())) {
            throw new NotFoundException("Archive.org item is not available: " + identifier);
        }
        return item;
    }

    // ---- Allowlist / public-domain gate -------------------------------------

    /** Creative Commons public-domain licences only (mark 1.0, CC0, legacy "publicdomain"). */
    static boolean isPublicDomain(String licenseUrl) {
        if (licenseUrl == null || licenseUrl.isBlank()) {
            return false;
        }
        try {
            URI u = URI.create(licenseUrl.trim());
            if (!"http".equalsIgnoreCase(u.getScheme()) && !"https".equalsIgnoreCase(u.getScheme())) {
                return false;
            }
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!host.equals("creativecommons.org") && !host.equals("www.creativecommons.org")) {
                return false;
            }
            String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
            return path.equals("/publicdomain") || path.startsWith("/publicdomain/")
                    || path.equals("/licenses/publicdomain") || path.startsWith("/licenses/publicdomain/");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean allowed(String licenseUrl, String identifier, List<String> collections) {
        if (!isPublicDomain(licenseUrl)) {
            return false;
        }
        Set<String> entries = allowlist();
        if (entries.contains(identifier.toLowerCase(Locale.ROOT))) {
            return true;
        }
        for (String c : collections) {
            if (entries.contains("collection:" + c.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** Re-read every call so edits take effect without a restart; missing = empty. */
    private Set<String> allowlist() {
        Set<String> entries = new HashSet<>();
        try {
            if (Files.isRegularFile(allowlistFile)) {
                for (String line : Files.readAllLines(allowlistFile, StandardCharsets.UTF_8)) {
                    String s = line.trim();
                    if (!s.isEmpty() && !s.startsWith("#")) {
                        entries.add(s.toLowerCase(Locale.ROOT));
                    }
                }
            }
        } catch (IOException ex) {
            // fail closed: an unreadable allowlist allows nothing
        }
        return entries;
    }

    // ---- Download cache -----------------------------------------------------

    private Path cachedFile(String identifier, String filename) {
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException ex) {
            throw new UpstreamFailedException("Cannot create archive cache: " + ex.getMessage());
        }
        Path target = cacheDir.resolve(cacheName(identifier, filename));
        if (Files.isRegularFile(target)) {
            touch(target);
            return target;
        }
        URI url = URI.create(base + "/download/" + enc(identifier) + "/" + enc(filename));
        Path tmp = null;
        try {
            tmp = Files.createTempFile(cacheDir, "dl-", ".tmp");
            try (InputStream in = open(url); OutputStream out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > cacheBytes) {
                        throw new UpstreamFailedException("Archive.org file exceeds the download cache cap");
                    }
                    out.write(buf, 0, n);
                }
            }
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            evict(target);
            return target;
        } catch (IOException ex) {
            deleteQuietly(tmp);
            throw new UpstreamFailedException("Archive.org download failed: " + ex.getMessage());
        } catch (RuntimeException ex) {
            deleteQuietly(tmp);
            throw ex;
        }
    }

    /** Drops least-recently-used files until the cache fits; {@code keep} is never evicted. */
    private void evict(Path keep) {
        try (Stream<Path> files = Files.list(cacheDir)) {
            List<Path> cached = new ArrayList<>();
            for (Path p : files.filter(Files::isRegularFile).toList()) {
                if (!p.getFileName().toString().startsWith("dl-")) {
                    cached.add(p);
                }
            }
            long total = 0;
            for (Path p : cached) {
                total += Files.size(p);
            }
            if (total <= cacheBytes) {
                return;
            }
            cached.sort(Comparator.comparingLong(ArchiveSource::mtime));
            for (Path p : cached) {
                if (total <= cacheBytes) {
                    break;
                }
                if (p.equals(keep)) {
                    continue;
                }
                long size = Files.size(p);
                if (Files.deleteIfExists(p)) {
                    total -= size;
                }
            }
        } catch (IOException ex) {
            // eviction is best-effort; the next download retries it
        }
    }

    private static long mtime(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    private static void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
        } catch (IOException ex) {
            // best-effort LRU hint
        }
    }

    private static void deleteQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // tmp cleanup only
            }
        }
    }

    private static String cacheName(String identifier, String filename) {
        String ext = "";
        int dot = filename.lastIndexOf('.');
        if (dot > 0) {
            String candidate = filename.substring(dot).toLowerCase(Locale.ROOT);
            if (candidate.matches("\\.[a-z0-9]{1,5}")) {
                ext = candidate;
            }
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((identifier + "/" + filename).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 32) + ext;
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    // ---- HTTP ---------------------------------------------------------------

    private InputStream open(URI uri) {
        int attempt = 0;
        while (true) {
            try {
                HttpResponse<InputStream> resp = send(uri);
                int code = resp.statusCode();
                if (code == 200) {
                    return resp.body();
                }
                resp.body().close();
                if (code == 404) {
                    throw new NotFoundException("Archive.org 404 for " + uri.getPath());
                }
                if (code == 429) {
                    throw new RateLimitedException("Archive.org rate limit reached");
                }
                if (code >= 500 && attempt < maxRetries) {
                    sleep(backoffMs << attempt);
                    attempt++;
                    continue;
                }
                throw new UpstreamFailedException("Archive.org HTTP " + code + " for " + uri.getPath());
            } catch (HttpTimeoutException ex) {
                throw new UpstreamTimeoutException("Archive.org timed out after " + timeoutMs + "ms");
            } catch (IOException ex) {
                if (attempt < maxRetries) {
                    sleep(backoffMs << attempt);
                    attempt++;
                    continue;
                }
                throw new UpstreamFailedException("Archive.org request failed: " + ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new UpstreamFailedException("Archive.org request interrupted");
            }
        }
    }

    /** GET, following redirects only to archive.org hosts (or the configured base host). */
    private HttpResponse<InputStream> send(URI uri) throws IOException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpRequest request = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("User-Agent", UA)
                    .GET()
                    .build();
            HttpResponse<InputStream> resp = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int code = resp.statusCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = resp.headers().firstValue("Location").orElse(null);
                resp.body().close();
                if (location == null) {
                    throw new IOException("Redirect without Location");
                }
                URI next = current.resolve(location);
                if (!allowedRedirect(next)) {
                    throw new UpstreamFailedException("Archive.org redirect to disallowed host: " + next.getHost());
                }
                current = next;
                continue;
            }
            return resp;
        }
        throw new UpstreamFailedException("Archive.org too many redirects");
    }

    private boolean allowedRedirect(URI target) {
        String host = target.getHost();
        if (host == null) {
            return false;
        }
        host = host.toLowerCase(Locale.ROOT);
        String scheme = target.getScheme() == null ? "" : target.getScheme().toLowerCase(Locale.ROOT);
        String baseScheme = base.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals(baseScheme)) {
            return false;
        }
        return host.equals("archive.org") || host.endsWith(".archive.org") || host.equalsIgnoreCase(base.getHost());
    }

    private JSONObject json(URI uri) {
        // open() throws the domain exceptions itself; only parse/read failures are wrapped here
        try (InputStream in = open(uri)) {
            byte[] body = in.readNBytes(MAX_JSON_BYTES);
            Object root = new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(new String(body, StandardCharsets.UTF_8));
            if (root instanceof JSONObject object) {
                return object;
            }
        } catch (IOException ex) {
            throw new UpstreamFailedException("Archive.org response unreadable: " + ex.getMessage());
        } catch (NotFoundException | RateLimitedException | UpstreamFailedException | UpstreamTimeoutException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new UpstreamFailedException("Archive.org returned invalid JSON: " + ex.getMessage());
        }
        throw new UpstreamFailedException("Archive.org returned invalid JSON");
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- Model helpers ------------------------------------------------------

    private WorkEntity archiveWork(String workId) {
        return works.findById(Long.valueOf(workId))
                .filter(w -> ID.equals(w.getSourceId()))
                .orElseThrow(() -> new NotFoundException("Unknown work: " + workId));
    }

    private ChapterEntity chapter(String chapterId) {
        Long id = Long.valueOf(chapterId);
        return chapters.findById(id)
                .flatMap(c -> works.findById(c.getWorkId())
                        .filter(w -> ID.equals(w.getSourceId()))
                        .map(w -> c))
                .orElseThrow(() -> new NotFoundException("Unknown chapter: " + chapterId));
    }

    private WorkEntity upsertWork(String identifier, String title) {
        return works.findBySourceIdAndExternalId(ID, identifier)
                .map(existing -> {
                    if (!title.equals(existing.getTitle())) {
                        existing.setTitle(title);
                        return works.save(existing);
                    }
                    return existing;
                })
                .orElseGet(() -> {
                    WorkEntity created = new WorkEntity();
                    created.setSourceId(ID);
                    created.setExternalId(identifier);
                    created.setTitle(title);
                    created.setCoverUrl(cover(identifier));
                    return works.save(created);
                });
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        return (T) cache.get(key, k -> loader.get());
    }

    private static String cover(String identifier) {
        return "https://archive.org/services/img/" + enc(identifier);
    }

    private static boolean isComicFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return (lower.endsWith(".cbz") || lower.endsWith(".pdf"))
                && !name.contains("/") && !name.contains("\\") && !name.contains("..");
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static List<String> collections(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof JSONArray arr) {
            for (Object o : arr) {
                if (o != null) {
                    out.add(o.toString());
                }
            }
        } else if (value instanceof String s && !s.isBlank()) {
            out.add(s);
        }
        return out;
    }

    private static JSONObject object(Object value) {
        return value instanceof JSONObject o ? o : new JSONObject();
    }

    private static String str(JSONObject o, String key) {
        Object v = o == null ? null : o.get(key);
        return v == null ? null : v.toString();
    }

    private static String str(JSONObject o, String key, String fallback) {
        String s = str(o, key);
        return s == null || s.isBlank() ? fallback : s;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private record ItemFile(String name, String format) {}

    private record Item(String identifier, String title, String licenseUrl,
                        List<String> collections, List<ItemFile> files) {}
}
