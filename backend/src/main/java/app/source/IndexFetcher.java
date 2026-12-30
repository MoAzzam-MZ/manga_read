package app.source;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.springframework.boot.CommandLineRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;

import app.source.model.SourceEntity;
import app.source.model.SyncRunEntity;

/**
 * Syncs sources from both extension indexes on startup and on a schedule
 * (manga.source.sync-interval-minutes, default 60). Every entry from both indexes is
 * registered -- no filtering or whitelist. Sources missing from an index are
 * marked inactive, never hard-deleted. Raw index JSON is cached to disk so the
 * app still starts when GitHub is unreachable (served from cache, logged stale).
 * <p>
 * Format: both index.json files publish
 * {@code {"extensionList": {"extensions": [{"sources": [{"id", "name", "language", "homeUrl"}]}]}}}.
 * Unknown fields are ignored; sources without an id or name are skipped with a warning.
 */
@Component
public class IndexFetcher implements CommandLineRunner {

    private static final List<String> INDEXES = List.of(
            "https://raw.githubusercontent.com/Suwayomi/tachiyomi-extension/repo/index.json",
            "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json");

    private final IndexHttp http;
    private final SourceRepository sources;
    private final SyncRunRepository runs;
    private final SourceProperties props;

    // Spring property (not System.getProperty) so Spring tests can disable it
    // via @SpringBootTest(properties = "manga.source.sync-on-startup=false")
    @org.springframework.beans.factory.annotation.Value("${manga.source.sync-on-startup:true}")
    private boolean syncOnStartup;

    public IndexFetcher(IndexHttp http, SourceRepository sources, SyncRunRepository runs,
                        SourceProperties props) {
        this.http = http;
        this.sources = sources;
        this.runs = runs;
        this.props = props;
    }

    @Override
    public void run(String... args) {
        if (!syncOnStartup) {
            return;
        }
        sync();
    }

    /**
     * Sync trigger: on the configured schedule and via {@code POST /admin/sync}.
     */
    /** Scheduled trigger honours the same switch as startup so tests with
     *  sync-on-startup=false never hit live GitHub. */
    @Scheduled(fixedDelayString = "${manga.source.sync-interval-minutes:60}", timeUnit = TimeUnit.MINUTES)
    public void scheduledSync() {
        if (syncOnStartup) {
            sync();
        }
    }

    public SyncRunEntity sync() {
        SyncRunEntity run = new SyncRunEntity();
        run.setStartedAt(Instant.now());
        List<SourceDto> merged = new ArrayList<>();
        Set<String> unavailableOrigins = new TreeSet<>();
        for (String url : INDEXES) {
            String origin = origin(url);
            byte[] bytes = fetchWithRetry(url);
            if (bytes == null) {
                bytes = readCache(origin);
                if (bytes == null) {
                    run.setError(append(run.getError(), origin + " unavailable"));
                    unavailableOrigins.add(origin);
                    continue;
                }
                System.out.println("IndexFetcher: serving stale cache for " + origin);
            }
            List<SourceDto> dtos = parse(bytes, origin);
            if (dtos == null) {
                // don't cache corrupt bytes over the last good cache file
                run.setError(append(run.getError(), origin + " unparseable index"));
                unavailableOrigins.add(origin);
                continue;
            }
            writeCache(origin, bytes);
            merged.addAll(dtos);
        }

        Map<String, SourceDto> byId = new LinkedHashMap<>();
        int conflicts = 0;
        for (SourceDto dto : merged) {
            if (byId.put(dto.id(), dto) != null) {
                conflicts++;
                System.out.println("IndexFetcher: conflict on source id " + dto.id() + " -- later index wins");
            }
        }

        Instant now = Instant.now();
        Set<String> seen = new TreeSet<>();
        int added = 0;
        for (SourceDto dto : byId.values()) {
            SourceEntity entity = sources.findById(dto.id()).orElse(null);
            boolean isNew = entity == null;
            if (isNew) {
                entity = new SourceEntity();
                entity.setId(dto.id());
                entity.setFirstSeen(now);
                added++;
            }
            entity.setName(dto.name());
            entity.setLang(dto.lang());
            entity.setType(dto.type());
            entity.setBaseUrl(dto.baseUrl());
            entity.setIndexOrigin(dto.indexOrigin());
            entity.setLastSeen(now);
            entity.setIsActive(true);
            sources.save(entity);
            seen.add(dto.id());
        }
        int removed = 0;
        for (SourceEntity active : sources.findByActiveTrue()) {
            // never deactivate sources just because their index fetch failed this run
            if (active.getIndexOrigin() != null
                    && unavailableOrigins.contains(active.getIndexOrigin())) {
                continue;
            }
            if (!seen.contains(active.getId())) {
                active.setIsActive(false);
                sources.save(active);
                removed++;
            }
        }
        run.setFinishedAt(now);
        run.setSourcesAdded(added);
        run.setSourcesRemoved(removed);
        run.setError(conflicts > 0 ? (run.getError() == null ? "conflicts: " + conflicts : run.getError() + "; conflicts: " + conflicts) : run.getError());
        runs.save(run);
        System.out.println("IndexFetcher: sync complete added=" + added + " removed=" + removed + " conflicts=" + conflicts);
        return run;
    }

    private byte[] fetchWithRetry(String url) {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return http.get(url);
            } catch (Exception ex) {
                last = ex;
                System.out.println("IndexFetcher: attempt " + (attempt + 1) + " failed for " + url + ": " + ex.getMessage());
                sleep(1000L * (attempt + 1));
            }
        }
        System.out.println("IndexFetcher: giving up on " + url + " after 3 attempts (" + last.getMessage() + ")");
        return null;
    }

    private void sleep(long millis) {
        try { Thread.sleep(millis); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
    }

    /**
     * Parses an index; returns null when the bytes are unparseable so the
     * caller treats that origin as unavailable (and keeps its cache and
     * sources intact).
     */
    private List<SourceDto> parse(byte[] bytes, String origin) {
        try {
            Object root = new JSONParser().parse(bytes);
            if (!(root instanceof JSONObject)) {
                throw new IllegalArgumentException("index is not a JSON object");
            }
            JSONObject object = (JSONObject) root;
            Object extListObj = object.get("extensionList");
            if (!(extListObj instanceof JSONObject)) {
                throw new IllegalArgumentException("missing extensionList object");
            }
            Object extsObj = ((JSONObject) extListObj).get("extensions");
            if (!(extsObj instanceof JSONArray)) {
                throw new IllegalArgumentException("missing extensionList.extensions array");
            }
            List<SourceDto> out = new ArrayList<>();
            for (Object extObj : (JSONArray) extsObj) {
                if (!(extObj instanceof JSONObject)) {
                    continue;
                }
                Object sourcesObj = ((JSONObject) extObj).get("sources");
                if (!(sourcesObj instanceof JSONArray)) {
                    continue;
                }
                for (Object entryObj : (JSONArray) sourcesObj) {
                    if (!(entryObj instanceof JSONObject)) {
                        continue;
                    }
                    JSONObject node = (JSONObject) entryObj;
                    String id = node.getAsString("id");
                    String name = node.getAsString("name");
                    if (id == null || id.isBlank() || name == null || name.isBlank()) {
                        System.out.println("IndexFetcher: skipping source with empty id or name from " + origin);
                        continue;
                    }
                    out.add(new SourceDto(id, name, node.getAsString("homeUrl"),
                            node.getAsString("language"), origin, "tachiyomi"));
                }
            }
            return out;
        } catch (Exception ex) {
            System.out.println("IndexFetcher: unparseable index from " + origin + ": " + ex.getMessage());
            return null;
        }
    }

    private Path cacheFile(String origin) {
        Path dir = props.getCacheDir();
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {}
        return dir.resolve(origin.replaceAll("[^a-zA-Z0-9.-]", "_") + ".json");
    }

    private void writeCache(String origin, byte[] bytes) {
        try {
            Files.write(cacheFile(origin), bytes);
        } catch (IOException ex) {
            System.out.println("IndexFetcher: cannot write cache for " + origin + ": " + ex.getMessage());
        }
    }

    private byte[] readCache(String origin) {
        try {
            var file = cacheFile(origin);
            if (Files.isRegularFile(file)) {
                return Files.readAllBytes(file);
            }
        } catch (IOException ignored) {}
        return null;
    }

    private static String append(String current, String addition) {
        return current == null ? addition : current + "; " + addition;
    }

    /** Host plus first path segment, so two indexes on the same host get
     *  distinct cache files and distinct unavailable-origin keys. */
    private static String origin(String url) {
        try {
            java.net.URI uri = new java.net.URI(url);
            String[] parts = uri.getPath() == null ? new String[0] : uri.getPath().split("/");
            return parts.length > 1 ? uri.getHost() + "/" + parts[1] : uri.getHost();
        } catch (Exception ex) {
            return "unknown";
        }
    }

    private record SourceDto(String id, String name, String baseUrl, String lang, String indexOrigin, String type) {}
}
