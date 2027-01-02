package app.source;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;

/** Runs the {@link SourceContractTest} contract against {@link LocalSource}. */
class LocalSourceContractTest extends SourceContractTest {

    @TempDir
    Path tempDir;

    private LocalSource source;

    @BeforeEach
    void setUp() throws IOException {
        Path series = Files.createDirectories(tempDir.resolve("Probe Series"));
        Files.write(series.resolve("ch1.cbz"), cbz(PNG, PNG));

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
        when(works.findBySourceIdAndTitleContainingIgnoreCase(anyString(), anyString(), any(Pageable.class)))
                .thenAnswer(i -> {
                    String q = ((String) i.getArgument(1)).toLowerCase();
                    List<WorkEntity> hits = workStore.values().stream()
                            .filter(w -> w.getSourceId().equals(i.getArgument(0))
                                    && w.getTitle().toLowerCase().contains(q))
                            .sorted(Comparator.comparing(WorkEntity::getTitle))
                            .toList();
                    return new PageImpl<>(hits, i.getArgument(2), hits.size());
                });
        when(works.existsById(anyLong())).thenAnswer(i -> workStore.containsKey(i.<Long>getArgument(0)));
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
        when(chapters.findByWorkIdOrderByNumberAsc(anyLong())).thenAnswer(i -> chapterStore.values().stream()
                .filter(c -> c.getWorkId().equals(i.getArgument(0)))
                .sorted(Comparator.comparing(ChapterEntity::getNumber))
                .toList());

        SourceProperties props = new SourceProperties();
        props.setLibraryDir(tempDir);
        source = new LocalSource(works, chapters, props);
    }

    @Override
    Source source() {
        return source;
    }

    @Override
    String searchTerm() {
        return "Probe";
    }

    @Override
    String expectedTitle() {
        return "Probe Series";
    }

    @Override
    String expectedChapterTitle() {
        return "ch1";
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
