package app.source;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;

/** Runs the {@link SourceContractTest} contract against {@link ArchiveSource}. */
class ArchiveSourceContractTest extends SourceContractTest {

    private static final String PD_MARK = "https://creativecommons.org/publicdomain/mark/1.0/";

    private static WireMockServer server;

    @TempDir
    Path tempDir;

    private ArchiveSource source;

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
        Map<Long, WorkEntity> workStore = new HashMap<>();
        Map<Long, ChapterEntity> chapterStore = new HashMap<>();
        long[] ids = {1, 1};
        WorkRepository works = mock(WorkRepository.class);
        ChapterRepository chapters = mock(ChapterRepository.class);

        when(works.findBySourceIdAndExternalId(anyString(), anyString())).thenAnswer(i -> workStore.values().stream()
                .filter(w -> w.getSourceId().equals(i.getArgument(0)) && w.getExternalId().equals(i.getArgument(1)))
                .findFirst());
        when(works.save(any())).thenAnswer(i -> {
            WorkEntity w = i.getArgument(0);
            if (w.getId() == null) {
                w.setId(ids[0]++);
            }
            workStore.put(w.getId(), w);
            return w;
        });
        when(works.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(workStore.get(i.<Long>getArgument(0))));
        when(chapters.findByWorkIdAndExternalId(anyLong(), anyString())).thenAnswer(i -> chapterStore.values().stream()
                .filter(c -> c.getWorkId().equals(i.getArgument(0)) && c.getExternalId().equals(i.getArgument(1)))
                .findFirst());
        when(chapters.save(any())).thenAnswer(i -> {
            ChapterEntity c = i.getArgument(0);
            if (c.getId() == null) {
                c.setId(ids[1]++);
            }
            chapterStore.put(c.getId(), c);
            return c;
        });
        when(chapters.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(chapterStore.get(i.<Long>getArgument(0))));

        server.stubFor(get(urlPathEqualTo("/advancedsearch.php")).willReturn(aResponse().withStatus(200)
                .withBody("{\"response\":{\"numFound\":1,\"docs\":[{\"identifier\":\"item1\","
                        + "\"title\":\"Item One\",\"licenseurl\":\"" + PD_MARK + "\","
                        + "\"collection\":[\"comics\"]}]}}")));
        server.stubFor(get(urlPathEqualTo("/metadata/item1")).willReturn(aResponse().withStatus(200)
                .withBody("{\"metadata\":{\"identifier\":\"item1\",\"title\":\"Item One\","
                        + "\"licenseurl\":\"" + PD_MARK + "\",\"collection\":[\"comics\"]},"
                        + "\"files\":[{\"name\":\"chapter1.cbz\",\"format\":\"whatever\"}]}")));
        server.stubFor(get(urlPathEqualTo("/download/item1/chapter1.cbz"))
                .willReturn(aResponse().withStatus(200).withBody(cbz(PNG, PNG))));

        Path allowlist = tempDir.resolve("allowlist.txt");
        Files.writeString(allowlist, "item1\n");
        source = new ArchiveSource(works, chapters, new SourceProperties(), 10 * 1024 * 1024,
                "http://localhost:" + server.port(), allowlist.toString(),
                tempDir.resolve("cache").toString(), 5000, 1, 2);
    }

    @Override
    Source source() {
        return source;
    }

    @Override
    String searchTerm() {
        return "detectives";
    }

    @Override
    String expectedTitle() {
        return "Item One";
    }

    @Override
    String expectedChapterTitle() {
        return "chapter1";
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
}
