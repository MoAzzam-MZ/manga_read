package app.source;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;

/**
 * Source-contract tests for {@link ArchiveSource} against WireMock: the full
 * search -> details -> chapters -> pages -> bytes flow plus the public-domain +
 * allowlist gate, redirect policy, backoff, timeout and cache eviction.
 */
class ArchiveSourceTest {

    private static final String PD_MARK = "https://creativecommons.org/publicdomain/mark/1.0/";
    private static final String PD_ZERO = "http://creativecommons.org/publicdomain/zero/1.0/";
    private static final String CC_BY_NC = "http://creativecommons.org/licenses/by-nc-nd/3.0/";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1};

    private static WireMockServer server;

    @TempDir
    Path tempDir;

    private WorkRepository works;
    private ChapterRepository chapters;
    private Map<Long, WorkEntity> workStore;
    private Map<Long, ChapterEntity> chapterStore;
    private long nextWorkId;
    private long nextChapterId;
    private Path allowlistFile;
    private Path cacheDir;

    @BeforeAll
    static void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    @AfterEach
    void reset() {
        server.resetAll();
    }

    @BeforeEach
    void setUp() throws IOException {
        workStore = new HashMap<>();
        chapterStore = new HashMap<>();
        nextWorkId = 1;
        nextChapterId = 1;
        works = mock(WorkRepository.class);
        chapters = mock(ChapterRepository.class);
        when(works.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(workStore.get(i.<Long>getArgument(0))));
        when(works.findBySourceIdAndExternalId(anyString(), anyString())).thenAnswer(i -> workStore.values().stream()
                .filter(w -> w.getSourceId().equals(i.getArgument(0)) && w.getExternalId().equals(i.getArgument(1)))
                .findFirst());
        when(works.save(any())).thenAnswer(i -> {
            WorkEntity w = i.getArgument(0);
            if (w.getId() == null) {
                w.setId(nextWorkId++);
            }
            workStore.put(w.getId(), w);
            return w;
        });
        when(chapters.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(chapterStore.get(i.<Long>getArgument(0))));
        when(chapters.findByWorkIdAndExternalId(anyLong(), anyString())).thenAnswer(i -> chapterStore.values().stream()
                .filter(c -> c.getWorkId().equals(i.getArgument(0)) && c.getExternalId().equals(i.getArgument(1)))
                .findFirst());
        when(chapters.save(any())).thenAnswer(i -> {
            ChapterEntity c = i.getArgument(0);
            if (c.getId() == null) {
                c.setId(nextChapterId++);
            }
            chapterStore.put(c.getId(), c);
            return c;
        });
        allowlistFile = tempDir.resolve("allowlist.txt");
        cacheDir = tempDir.resolve("cache");
    }

    // ---- contract: full flow for a public-domain, allowlisted item ----------

    @Test
    void publicDomainAllowlistedItemFullFlow() throws Exception {
        Files.writeString(allowlistFile, "# comment\ncollection:comics_inbox\n");
        byte[] cbz = cbz(PNG, PNG);
        byte[] pdf = pdf(2);
        stubSearch(doc("item1", "Item One", PD_MARK, "comics_inbox"));
        stubMetadata(metadataJson("item1", "Item One", PD_MARK, "comics_inbox",
                "chapter1.cbz", "chapter2.pdf", "notes.txt"));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter1.cbz"))
                .willReturn(aResponse().withStatus(200).withBody(cbz)));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter2.pdf"))
                .willReturn(aResponse().withStatus(200).withBody(pdf)));

        ArchiveSource source = source();

        Page<Source.WorkSummary> results = source.search("detectives", 0, 20);
        assertEquals(1, results.content().size());
        String workId = results.content().get(0).id();
        assertEquals("Item One", results.content().get(0).title());

        Source.WorkDetails details = source.details(workId);
        assertEquals("Item One", details.title());
        assertEquals("item1", details.externalId());

        List<Source.ChapterSummary> chs = source.chapters(workId);
        assertEquals(2, chs.size());
        assertEquals("chapter1", chs.get(0).title());
        assertEquals("chapter2", chs.get(1).title());

        // CBZ chapter: two image pages
        List<Source.PageRef> cbzPages = source.pages(chs.get(0).id());
        assertEquals(2, cbzPages.size());
        assertArrayEquals(PNG, source.pageBytes(chs.get(0).id(), 0));

        // PDF chapter: two rendered pages
        List<Source.PageRef> pdfPages = source.pages(chs.get(1).id());
        assertEquals(2, pdfPages.size());
        byte[] first = source.pageBytes(chs.get(1).id(), 0);
        assertTrue(first.length > 4 && (first[0] & 0xff) == 0x89 && first[1] == 'P' && first[2] == 'N' && first[3] == 'G');

        // every request carries the project User-Agent
        server.verify(getRequestedFor(urlPathEqualTo("/advancedsearch.php"))
                .withHeader("User-Agent", equalTo("manga-reader/0.1.0")));
        server.verify(getRequestedFor(urlPathEqualTo("/metadata/item1"))
                .withHeader("User-Agent", equalTo("manga-reader/0.1.0")));
    }

    // ---- the two-condition gate (must BOTH hold) -----------------------------

    @Test
    void rejectsNonPublicDomainItemEvenWhenAllowlisted() throws IOException {
        Files.writeString(allowlistFile, "ccby-item\ncollection:comics_inbox\n");
        stubSearch(doc("ccby-item", "Not PD", CC_BY_NC, "comics_inbox"));

        assertTrue(source().search("x", 0, 20).content().isEmpty());
    }

    @Test
    void rejectsPublicDomainItemNotInAllowlist() throws IOException {
        Files.writeString(allowlistFile, "some-other-item\ncollection:other_collection\n");
        stubSearch(doc("pd-item", "Public Domain", PD_MARK, "comics"));

        var page = source().search("x", 0, 20);
        assertTrue(page.content().isEmpty());
        assertEquals(0, page.total(), "filtered-out candidates must not leak into total");
    }

    @Test
    void emptyOrMissingAllowlistShowsNothing() {
        stubSearch(doc("pd-item", "Public Domain", PD_ZERO, "comics"));

        // missing file
        assertTrue(source().search("x", 0, 20).content().isEmpty());
    }

    @Test
    void identifierAllowlistEntryIsEnough() throws IOException {
        Files.writeString(allowlistFile, "pd-item\n");
        stubSearch(doc("pd-item", "Public Domain", PD_ZERO, "comics"));

        assertEquals(1, source().search("x", 0, 20).content().size());
    }

    @Test
    void detailsRejectsNonPublicDomainAllowlistedItem() throws IOException {
        Files.writeString(allowlistFile, "ccby-item\n");
        WorkEntity work = putWork("ccby-item", "CC-BY Item");
        stubMetadata(metadataJson("ccby-item", "CC-BY Item", CC_BY_NC, "comics"));

        assertThrows(NotFoundException.class, () -> source().details(String.valueOf(work.getId())));
    }

    @Test
    void detailsRejectsPublicDomainItemNotAllowlisted() throws IOException {
        Files.writeString(allowlistFile, "someone-else\n");
        WorkEntity work = putWork("pd-item", "PD Item");
        stubMetadata(metadataJson("pd-item", "PD Item", PD_MARK, "comics"));

        assertThrows(NotFoundException.class, () -> source().details(String.valueOf(work.getId())));
    }

    @Test
    void publicDomainLicenceDetection() {
        assertTrue(ArchiveSource.isPublicDomain(PD_MARK));
        assertTrue(ArchiveSource.isPublicDomain(PD_ZERO));
        assertTrue(ArchiveSource.isPublicDomain("http://creativecommons.org/licenses/publicdomain/"));
        assertFalse(ArchiveSource.isPublicDomain(CC_BY_NC));
        assertFalse(ArchiveSource.isPublicDomain("https://example.org/publicdomain/mark/1.0/"));
        assertFalse(ArchiveSource.isPublicDomain(""));
        assertFalse(ArchiveSource.isPublicDomain(null));
    }

    // ---- redirects, errors, backoff, timeout ---------------------------------

    @Test
    void followsRedirectWithinArchiveHost() throws Exception {
        Files.writeString(allowlistFile, "item1\n");
        byte[] cbz = cbz(PNG, PNG);
        stubSearch(doc("item1", "Item One", PD_MARK, "comics"));
        stubMetadata(metadataJson("item1", "Item One", PD_MARK, "comics", "chapter1.cbz"));
        server.stubFor(get(urlEqualTo("/download/item1/chapter1.cbz"))
                .atPriority(1)
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/download/item1/chapter1.cbz?cdn=1")));
        server.stubFor(get(urlEqualTo("/download/item1/chapter1.cbz?cdn=1"))
                .atPriority(2)
                .willReturn(aResponse().withStatus(200).withBody(cbz)));

        ArchiveSource source = source();
        String workId = source.search("x", 0, 20).content().get(0).id();
        String chapterId = source.chapters(workId).get(0).id();
        assertEquals(2, source.pages(chapterId).size());
    }

    @Test
    void rejectsRedirectOutsideArchiveHost() throws Exception {
        Files.writeString(allowlistFile, "item1\n");
        stubSearch(doc("item1", "Item One", PD_MARK, "comics"));
        stubMetadata(metadataJson("item1", "Item One", PD_MARK, "comics", "chapter1.cbz"));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter1.cbz"))
                .willReturn(aResponse().withStatus(302).withHeader("Location", "https://evil.example.com/chapter1.cbz")));

        ArchiveSource source = source();
        String workId = source.search("x", 0, 20).content().get(0).id();
        String chapterId = source.chapters(workId).get(0).id();
        assertThrows(UpstreamFailedException.class, () -> source.pages(chapterId));
    }

    @Test
    void rateLimitIsReported() {
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php")).willReturn(aResponse().withStatus(429)));
        assertThrows(RateLimitedException.class, () -> source().search("x", 0, 20));
    }

    @Test
    void serverErrorIsRetriedWithBackoff() {
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php"))
                .inScenario("retry").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500))
                .willSetStateTo("ok"));
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php"))
                .inScenario("retry").whenScenarioStateIs("ok")
                .willReturn(aResponse().withStatus(200).withBody(searchJson())));

        assertEquals(0, source().search("x", 0, 20).content().size());
        server.verify(2, getRequestedFor(urlPathEqualTo("/advancedsearch.php")));
    }

    @Test
    void serverErrorPersistingBecomesUpstreamFailure() {
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php")).willReturn(aResponse().withStatus(503)));
        assertThrows(UpstreamFailedException.class, () -> source().search("x", 0, 20));
        server.verify(3, getRequestedFor(urlPathEqualTo("/advancedsearch.php")));
    }

    @Test
    void slowResponseTimesOut() {
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(1500).withBody(searchJson())));
        ArchiveSource slow = new ArchiveSource(works, chapters, new SourceProperties(),
                10 * 1024 * 1024, "http://localhost:" + server.port(), allowlistFile.toString(),
                cacheDir.toString(), 300, 1, 0);
        assertThrows(UpstreamTimeoutException.class, () -> slow.search("x", 0, 20));
    }

    @Test
    void missingItemMetadataIsNotFound() {
        WorkEntity work = putWork("ghost", "Ghost");
        server.stubFor(get(urlPathEqualTo("/metadata/ghost")).willReturn(aResponse().withStatus(404)));
        assertThrows(NotFoundException.class, () -> source().details(String.valueOf(work.getId())));
    }

    // ---- download cache is size-capped and evicts the oldest ------------------

    @Test
    void downloadCacheEvictsOldestFileAtCap() throws Exception {
        Files.writeString(allowlistFile, "item1\n");
        byte[] cbz = cbz(PNG, PNG);
        byte[] pdf = pdf(2);
        stubSearch(doc("item1", "Item One", PD_MARK, "comics"));
        stubMetadata(metadataJson("item1", "Item One", PD_MARK, "comics", "chapter1.cbz", "chapter2.pdf"));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter1.cbz"))
                .willReturn(aResponse().withStatus(200).withBody(cbz)));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter2.pdf"))
                .willReturn(aResponse().withStatus(200).withBody(pdf)));

        // room for one file only
        ArchiveSource tight = new ArchiveSource(works, chapters, new SourceProperties(),
                Math.max(cbz.length, pdf.length), "http://localhost:" + server.port(),
                allowlistFile.toString(), cacheDir.toString(), 5000, 1, 2);
        String workId = tight.search("x", 0, 20).content().get(0).id();
        List<Source.ChapterSummary> chs = tight.chapters(workId);
        tight.pages(chs.get(0).id());
        Path first = onlyCachedFile();
        // pin the LRU order so mtime granularity can't tie the two files
        Files.setLastModifiedTime(first, FileTime.fromMillis(System.currentTimeMillis() - 60_000));
        tight.pages(chs.get(1).id());

        // the newest file survives; the older one is the one evicted
        assertNotEquals(first.getFileName(), onlyCachedFile().getFileName());
    }

    private Path onlyCachedFile() throws IOException {
        try (var files = Files.list(cacheDir)) {
            List<Path> all = files.filter(Files::isRegularFile).toList();
            assertEquals(1, all.size());
            return all.get(0);
        }
    }

    // ---- helpers --------------------------------------------------------------

    private ArchiveSource source() {
        return new ArchiveSource(works, chapters, new SourceProperties(),
                10 * 1024 * 1024, "http://localhost:" + server.port(), allowlistFile.toString(),
                cacheDir.toString(), 5000, 1, 2);
    }

    private WorkEntity putWork(String identifier, String title) {
        WorkEntity work = new WorkEntity();
        work.setId(nextWorkId++);
        work.setSourceId(ArchiveSource.ID);
        work.setExternalId(identifier);
        work.setTitle(title);
        workStore.put(work.getId(), work);
        return work;
    }

    private static void stubSearch(String... docs) {
        server.stubFor(get(urlPathEqualTo("/advancedsearch.php"))
                .willReturn(aResponse().withStatus(200).withBody(searchJson(docs))));
    }

    private static void stubMetadata(String json) {
        String id = between(json, "\"identifier\":\"", "\"");
        server.stubFor(get(urlPathEqualTo("/metadata/" + id))
                .willReturn(aResponse().withStatus(200).withBody(json)));
    }

    private static String searchJson(String... docs) {
        return "{\"response\":{\"numFound\":" + docs.length + ",\"docs\":[" + String.join(",", docs) + "]}}";
    }

    private static String doc(String identifier, String title, String license, String collection) {
        return "{\"identifier\":\"" + identifier + "\",\"title\":\"" + title
                + "\",\"licenseurl\":\"" + license + "\",\"collection\":[\"" + collection + "\"]}";
    }

    private static String metadataJson(String identifier, String title, String license, String collection,
                                       String... files) {
        StringBuilder sb = new StringBuilder("{\"metadata\":{");
        sb.append("\"identifier\":\"").append(identifier).append("\",");
        sb.append("\"title\":\"").append(title).append("\",");
        sb.append("\"licenseurl\":").append(license == null ? "null" : "\"" + license + "\"").append(",");
        sb.append("\"collection\":[\"").append(collection).append("\"]},\"files\":[");
        for (int i = 0; i < files.length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("{\"name\":\"").append(files[i]).append("\",\"format\":\"whatever\"}");
        }
        return sb.append("]}").toString();
    }

    private static String between(String s, String start, String end) {
        int a = s.indexOf(start) + start.length();
        return s.substring(a, s.indexOf(end, a));
    }

    private static byte[] cbz(byte[]... pages) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            int i = 1;
            for (byte[] page : pages) {
                zip.putNextEntry(new ZipEntry(String.format("%03d.png", i++)));
                zip.write(page);
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] pdf(int pages) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage(new PDRectangle(100, 100)));
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
