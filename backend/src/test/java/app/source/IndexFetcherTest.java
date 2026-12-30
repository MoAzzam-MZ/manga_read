package app.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.Example;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import app.source.model.SourceEntity;
import app.source.model.SyncRunEntity;

/**
 * Tests for {@link IndexFetcher} instantiated directly with hand-written fakes:
 * no Spring context, no network, no Mockito.
 */
class IndexFetcherTest {

    private static final String INDEX_1 = "https://raw.githubusercontent.com/Suwayomi/tachiyomi-extension/repo/index.json";
    private static final String INDEX_2 = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json";
    private static final String ORIGIN_1 = "raw.githubusercontent.com/Suwayomi";
    private static final String ORIGIN_2 = "raw.githubusercontent.com/keiyoushi";

    @TempDir
    private Path tempDir;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private PrintStream realOut;

    private SourceProperties props() {
        SourceProperties properties = new SourceProperties();
        properties.setCacheDir(tempDir.resolve("index-cache"));
        return properties;
    }

    private static byte[] index(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }

    @BeforeEach
    void captureSystemOut() {
        realOut = System.out;
        out.reset();
        System.setOut(new PrintStream(out));
    }

    @AfterEach
    void restoreSystemOut() {
        System.setOut(realOut);
    }

    private String log() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private Path cacheFile() {
        return tempDir.resolve("index-cache")
                .resolve(ORIGIN_1.replaceAll("[^a-zA-Z0-9.-]", "_") + ".json");
    }

    // 1. Full ingestion: parse fixture index across langs -> SourceDto fields correct.
    @Test
    void fullIngestionParsesAllLanguagesAndIndexes() throws Exception {
        FakeIndexHttp http = new FakeIndexHttp()
                .put(INDEX_1, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"One","homeUrl":"https://one"},
                                        {"language":"en","id":"s2","name":"Two","homeUrl":"https://two"}]}]}}
                        """))
                .put(INDEX_2, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"es","id":"s3","name":"Tres","homeUrl":"https://tres"}]}]}}
                        """));
        FakeSourceRepository sources = new FakeSourceRepository();
        FakeSyncRunRepository runs = new FakeSyncRunRepository();

        SyncRunEntity run = new IndexFetcher(http, sources, runs, props()).sync();

        SourceEntity one = sources.findById("s1").orElseThrow();
        assertEquals("One", one.getName());
        assertEquals("https://one", one.getBaseUrl());
        assertEquals("en", one.getLang());
        assertEquals(ORIGIN_1, one.getIndexOrigin());
        assertEquals("tachiyomi", one.getType());
        assertTrue(one.getIsActive());
        assertNotNull(one.getFirstSeen());
        assertNotNull(one.getLastSeen());

        SourceEntity two = sources.findById("s2").orElseThrow();
        assertEquals("https://two", two.getBaseUrl());

        SourceEntity tres = sources.findById("s3").orElseThrow();
        assertEquals("Tres", tres.getName());
        assertEquals("es", tres.getLang());

        assertEquals(3, sources.size());
        assertEquals(3, run.getSourcesAdded());
        assertEquals(0, run.getSourcesRemoved());
        assertNull(run.getError());
        assertTrue(Files.exists(cacheFile()));
    }

    // 2. Dedupe by id: same id in two indexes -> later index wins, one entry only.
    @Test
    void duplicateIdAcrossIndexesLaterIndexWins() throws Exception {
        FakeIndexHttp http = new FakeIndexHttp()
                .put(INDEX_1, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"One","homeUrl":"https://one"}]}]}}
                        """))
                .put(INDEX_2, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"Uno","homeUrl":"https://uno"}]}]}}
                        """));
        FakeSourceRepository sources = new FakeSourceRepository();
        FakeSyncRunRepository runs = new FakeSyncRunRepository();

        SyncRunEntity run = new IndexFetcher(http, sources, runs, props()).sync();

        SourceEntity s1 = sources.findById("s1").orElseThrow();
        assertEquals("Uno", s1.getName());
        assertEquals("https://uno", s1.getBaseUrl());
        assertEquals(1, sources.size());
        assertEquals(1, run.getSourcesAdded());
        assertNotNull(run.getError());
        assertTrue(run.getError().contains("conflicts: 1"));
    }

    // 3. Conflict logging: same id, different name -> warning is logged.
    @Test
    void duplicateIdWithDifferentNameLogsWarning() throws Exception {
        FakeIndexHttp http = new FakeIndexHttp()
                .put(INDEX_1, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"One","homeUrl":"https://one"}]}]}}
                        """))
                .put(INDEX_2, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"Uno","homeUrl":"https://uno"}]}]}}
                        """));
        FakeSourceRepository sources = new FakeSourceRepository();

        new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        assertTrue(log().contains("IndexFetcher: conflict on source id s1 -- later index wins"));
    }

    // 4. Inactive-not-delete: sources missing from the index are marked inactive, never removed.
    @Test
    void sourcesMissingFromIndexAreMarkedInactiveNeverHardDeleted() throws Exception {
        FakeSourceRepository sources = new FakeSourceRepository();
        SourceEntity stale = new SourceEntity();
        stale.setId("old");
        stale.setName("Old");
        stale.setBaseUrl("https://old");
        stale.setLang("en");
        stale.setIsActive(true);
        sources.save(stale);

        FakeIndexHttp http = new FakeIndexHttp()
                .put(INDEX_1, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s1","name":"One","homeUrl":"https://one"}]}]}}
                        """));

        SyncRunEntity run = new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        SourceEntity stillThere = sources.findById("old").orElseThrow();
        assertFalse(stillThere.getIsActive());
        assertEquals(2, sources.size()); // "old" retained plus "s1" added
        assertEquals(1, run.getSourcesRemoved());
    }

    // 5. Offline cache fallback: fetch returns null -> parse from cached bytes in cacheDir.
    @Test
    void nullFetchFallsBackToCachedIndex() throws Exception {
        Files.createDirectories(tempDir.resolve("index-cache"));
        Files.write(cacheFile(), index("""
                {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"s9","name":"Cached","homeUrl":"https://cached"}]}]}}
                """));

        FakeIndexHttp http = new FakeIndexHttp().put(INDEX_1, null);
        FakeSourceRepository sources = new FakeSourceRepository();

        new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        SourceEntity s9 = sources.findById("s9").orElseThrow();
        assertEquals("Cached", s9.getName());
        assertEquals("https://cached", s9.getBaseUrl());
        assertTrue(log().contains("IndexFetcher: serving stale cache for " + ORIGIN_1));
    }

    // 6. 500/timeout handling: fetchWithRetry retries 3 times with backoff then returns null,
    //    sync falls back to cache or empty without throwing.
    @Test
    void http500RetriesThreeTimesThenFallsBackToEmpty() throws Exception {
        FakeIndexHttp http = new FakeIndexHttp().fails(INDEX_1);
        FakeSourceRepository sources = new FakeSourceRepository();
        FakeSyncRunRepository runs = new FakeSyncRunRepository();

        SyncRunEntity run = new IndexFetcher(http, sources, runs, props()).sync();

        assertEquals(3, http.callsFor(INDEX_1));
        assertEquals(0, sources.size());
        assertNotNull(run.getError());
        assertTrue(run.getError().contains(ORIGIN_1 + " unavailable"));
        assertTrue(log().contains("giving up on " + INDEX_1));
    }

    // 7. One origin unavailable, the other fine: sources from the failed
    //    origin survive; stale sources from the working origin still deactivate.
    @Test
    void sourcesFromUnavailableOriginSurviveOtherStaleSourcesDeactivate() throws Exception {
        FakeSourceRepository sources = new FakeSourceRepository();
        sources.save(activeSource("a1", ORIGIN_1));
        sources.save(activeSource("a2", ORIGIN_2));
        sources.save(activeSource("a3", ORIGIN_2)); // stale: ORIGIN_2 works but omits a3

        FakeIndexHttp http = new FakeIndexHttp()
                .fails(INDEX_1)
                .put(INDEX_2, index("""
                        {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"a2","name":"A2","homeUrl":"https://a2"}]}]}}
                        """));

        SyncRunEntity run = new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        // a1 is from the unavailable origin -> kept active
        assertTrue(sources.findById("a1").orElseThrow().getIsActive());
        // a2 was in the working index -> refreshed active
        assertTrue(sources.findById("a2").orElseThrow().getIsActive());
        // a3 is stale on the working origin -> deactivated
        assertFalse(sources.findById("a3").orElseThrow().getIsActive());
        assertEquals(1, run.getSourcesRemoved());
        assertNotNull(run.getError());
        assertTrue(run.getError().contains(ORIGIN_1 + " unavailable"));
    }

    // 7b. Null indexOrigin is not shielded by the unavailable-origin guard.
    @Test
    void nullOriginSourceIsNotShieldedByUnavailableOriginGuard() throws Exception {
        FakeSourceRepository sources = new FakeSourceRepository();
        sources.save(activeSource("a2", null));

        FakeIndexHttp http = new FakeIndexHttp().fails(INDEX_1).fails(INDEX_2);

        SyncRunEntity run = new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        assertFalse(sources.findById("a2").orElseThrow().getIsActive());
        assertEquals(1, run.getSourcesRemoved());
    }

    // 8. Corrupt index: sources from that origin survive and the last good
    //    cache file is not overwritten.
    @Test
    void unparseableIndexDoesNotDeactivateSourcesOrOverwriteCache() throws Exception {
        Files.createDirectories(tempDir.resolve("index-cache"));
        byte[] goodCache = index("""
                {"extensionList":{"extensions":[{"name":"Ext","sources":[{"language":"en","id":"cached","name":"Cached","homeUrl":"https://cached"}]}]}}
                """);
        Files.write(cacheFile(), goodCache);

        FakeSourceRepository sources = new FakeSourceRepository();
        sources.save(activeSource("a1", ORIGIN_1));

        FakeIndexHttp http = new FakeIndexHttp()
                .put(INDEX_1, "not json at all".getBytes(StandardCharsets.UTF_8))
                .fails(INDEX_2);

        SyncRunEntity run = new IndexFetcher(http, sources, new FakeSyncRunRepository(), props()).sync();

        assertTrue(sources.findById("a1").orElseThrow().getIsActive());
        assertTrue(run.getError().contains(ORIGIN_1 + " unparseable index"));
        assertArrayEquals(goodCache, Files.readAllBytes(cacheFile()));
    }

    private static SourceEntity activeSource(String id, String indexOrigin) {
        SourceEntity entity = new SourceEntity();
        entity.setId(id);
        entity.setName(id);
        entity.setBaseUrl("https://" + id);
        entity.setLang("en");
        entity.setIndexOrigin(indexOrigin);
        entity.setIsActive(true);
        return entity;
    }

    /* ---------------------------------------------------------------- fakes */

    /** Fake IndexHttp: bytes per URL, null = fetch returned null, fails = throws every call. */
    static class FakeIndexHttp implements IndexHttp {

        private final Map<String, byte[]> responses = new LinkedHashMap<>();
        private final Set<String> failing = new LinkedHashSet<>();
        private final List<String> calls = new ArrayList<>();

        FakeIndexHttp put(String url, byte[] bytes) {
            responses.put(url, bytes);
            return this;
        }

        FakeIndexHttp fails(String url) {
            failing.add(url);
            return this;
        }

        @Override
        public byte[] get(String url) throws Exception {
            calls.add(url);
            if (failing.contains(url)) {
                throw new IOException("HTTP 500 for " + url);
            }
            return responses.get(url);
        }

        List<String> calls() {
            return List.copyOf(calls);
        }

        int callsFor(String url) {
            int count = 0;
            for (String called : calls) {
                if (url.equals(called)) {
                    count++;
                }
            }
            return count;
        }
    }

    /** In-memory SourceRepository. Only the methods IndexFetcher uses are implemented. */
    static class FakeSourceRepository implements SourceRepository {

        private final Map<String, SourceEntity> db = new LinkedHashMap<>();

        @Override
        public <S extends SourceEntity> S save(S entity) {
            db.put(entity.getId(), entity);
            return entity;
        }

        @Override
        public Optional<SourceEntity> findById(String id) {
            return Optional.ofNullable(db.get(id));
        }

        @Override
        public List<SourceEntity> findByActiveTrue() {
            List<SourceEntity> active = new ArrayList<>();
            for (SourceEntity entity : db.values()) {
                if (Boolean.TRUE.equals(entity.getIsActive())) {
                    active.add(entity);
                }
            }
            return active;
        }

        int size() {
            return db.size();
        }

        @Override
        public List<SourceEntity> findAll() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SourceEntity> findAllById(Iterable<String> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long count() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteById(String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(SourceEntity entity) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllById(Iterable<? extends String> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAll(Iterable<? extends SourceEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAll() {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> List<S> saveAll(Iterable<S> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> S saveAndFlush(S entity) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> List<S> saveAllAndFlush(Iterable<S> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void flush() {
            throw new UnsupportedOperationException();
        }

        @Override
        public SourceEntity getReferenceById(String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> Optional<S> findOne(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> List<S> findAll(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> List<S> findAll(Example<S> example, Sort sort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> Page<S> findAll(Example<S> example, Pageable pageable) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> long count(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity> boolean exists(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SourceEntity> findAll(Sort sort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Page<SourceEntity> findAll(Pageable pageable) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean existsById(String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SourceEntity getById(String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("deprecation")
        public SourceEntity getOne(String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SourceEntity> findByLang(String lang) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SourceEntity> findByActive(boolean active) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SourceEntity> findByLangAndActive(String lang, boolean active) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteInBatch(Iterable<SourceEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllInBatch() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllInBatch(Iterable<SourceEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllByIdInBatch(Iterable<String> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SourceEntity, R> R findBy(Example<S> example,
                java.util.function.Function<org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<S>, R> f) {
            throw new UnsupportedOperationException();
        }
    }

    /** In-memory SyncRunRepository. Only save() is used by IndexFetcher. */
    static class FakeSyncRunRepository implements SyncRunRepository {

        private SyncRunEntity saved;

        @Override
        public <S extends SyncRunEntity> S save(S entity) {
            saved = entity;
            return entity;
        }

        @Override
        public Optional<SyncRunEntity> findById(Long id) {
            return Optional.empty();
        }

        SyncRunEntity saved() {
            return saved;
        }

        @Override
        public List<SyncRunEntity> findAll() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SyncRunEntity> findAllById(Iterable<Long> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long count() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteById(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(SyncRunEntity entity) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllById(Iterable<? extends Long> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAll(Iterable<? extends SyncRunEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAll() {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> List<S> saveAll(Iterable<S> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> S saveAndFlush(S entity) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> List<S> saveAllAndFlush(Iterable<S> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void flush() {
            throw new UnsupportedOperationException();
        }

        @Override
        public SyncRunEntity getReferenceById(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> Optional<S> findOne(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> List<S> findAll(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> List<S> findAll(Example<S> example, Sort sort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> Page<S> findAll(Example<S> example, Pageable pageable) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> long count(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity> boolean exists(Example<S> example) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<SyncRunEntity> findAll(Sort sort) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Page<SyncRunEntity> findAll(Pageable pageable) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean existsById(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public SyncRunEntity getById(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        @SuppressWarnings("deprecation")
        public SyncRunEntity getOne(Long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteInBatch(Iterable<SyncRunEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllInBatch() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllInBatch(Iterable<SyncRunEntity> entities) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deleteAllByIdInBatch(Iterable<Long> ids) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <S extends SyncRunEntity, R> R findBy(Example<S> example,
                java.util.function.Function<org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<S>, R> f) {
            throw new UnsupportedOperationException();
        }
    }
}
