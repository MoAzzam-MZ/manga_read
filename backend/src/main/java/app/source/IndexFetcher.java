package app.source;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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
 * (SYNC_INTERVAL_MINUTES, default 60). Every entry from both indexes is
 * registered -- no filtering or whitelist. Sources missing from an index are
 * marked inactive, never hard-deleted. Raw index JSON is cached to disk so the
 * app still starts when GitHub is unreachable (served from cache, logged stale).
 * <p>
 * Format assumption: both index.min.json files publish
 * {@code {"langs": {"<lang>": [{"id", "name", "baseUrl", ...}]}}}. Unknown fields
 * are ignored; sources without an id are skipped with a warning.
 */
@Component
public class IndexFetcher implements CommandLineRunner {

    private static final List<String> INDEXES = List.of(
            "https://raw.githubusercontent.com/Suwayomi/tachiyomi-extension/repo/index.min.json",
            "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json");

    private final IndexHttp http;
    private final SourceRepository sources;
    private final SyncRunRepository runs;
    private final SourceProperties props;
    private final JSONParser parser = new JSONParser();

    private SyncRunEntity lastRun;

    public IndexFetcher(IndexHttp http, SourceRepository sources, SyncRunRepository runs,
                        SourceProperties props) {
        this.http = http;
        this.sources = sources;
        this.runs = runs;
        this.props = props;
    }

    @Override
    public void run(String... args) {
        if (!"true".equalsIgnoreCase(System.getProperty("manga.source.sync-on-startup", "true"))) {
            return;
        }
        sync();
    }

    /**
     * Manual sync trigger (also used by {@code POST /admin/sync}).
     */
    public SyncRunEntity sync() {
        SyncRunEntity run = new SyncRunEntity();
        run.setStartedAt(Instant.now());
        List<SourceDto> merged = new ArrayList<>();
        for (String url : INDEXES) {
            String origin = origin(url);
            byte[] bytes = fetchWithRetry(url);
            if (bytes == null) {
                bytes = readCache(origin);
                if (bytes == null) {
                    run.setError(append(run.getError(), origin + " unavailable"));
                    continue;
                }
                System.out.println("IndexFetcher: serving stale cache for " + origin);
            }
            writeCache(origin, bytes);
            merged.addAll(parse(bytes, origin));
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
            entity.setBaseUrl(dto.baseUrl());
            entity.setIndexOrigin(dto.indexOrigin());
            entity.setLastSeen(now);
            entity.setIsActive(true);
            sources.save(entity);
            seen.add(dto.id());
        }
        int removed = 0;
        for (SourceEntity active : sources.findByActiveTrue()) {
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
        lastRun = run;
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

    private List<SourceDto> parse(byte[] bytes, String origin) {
        try {
            Object root = parser.parse(bytes);
            if (!(root instanceof JSONObject)) {
                throw new IllegalArgumentException("index is not a JSON object");
            }
            JSONObject object = (JSONObject) root;
            Object langsObj = object.get("langs");
            if (!(langsObj instanceof JSONObject)) {
                throw new IllegalArgumentException("missing langs object");
            }
            JSONObject langs = (JSONObject) langsObj;
            List<SourceDto> out = new ArrayList<>();
            for (Object langKey : langs.keySet()) {
                String lang = String.valueOf(langKey);
                Object entriesObj = langs.get(langKey);
                if (!(entriesObj instanceof JSONArray)) {
                    System.out.println("IndexFetcher: skipping non-array entries for " + lang + " from " + origin);
                    continue;
                }
                for (Object entryObj : (JSONArray) entriesObj) {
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
                    out.add(new SourceDto(id, name, node.getAsString("baseUrl"), lang, origin));
                }
            }
            return out;
        } catch (Exception ex) {
            System.out.println("IndexFetcher: unparseable index from " + origin + ": " + ex.getMessage());
            return List.of();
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

    private static String origin(String url) {
        try {
            return new java.net.URI(url).getHost();
        } catch (Exception ex) {
            return "unknown";
        }
    }

    private record SourceDto(String id, String name, String baseUrl, String lang, String indexOrigin) {}
}
