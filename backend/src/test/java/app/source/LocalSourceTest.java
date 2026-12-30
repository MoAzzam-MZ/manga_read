package app.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import app.common.exceptions.NotFoundException;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

class LocalSourceTest {

    @TempDir Path tempDir;

    WorkRepository works;
    ChapterRepository chapters;
    SourceProperties props;
    LocalSource source;

    @BeforeEach
    void setUp() {
        works = mock(WorkRepository.class);
        chapters = mock(ChapterRepository.class);
        props = new SourceProperties();
        props.setLibraryDir(tempDir);
        source = new LocalSource(works, chapters, props);
    }

    @Test
    void naturalSortPutsCh2BeforeCh10() {
        assertTrue(LocalSource.naturalCompare("ch2", "ch10") < 0);
        assertTrue(LocalSource.naturalCompare("ch10", "ch2") > 0);
        assertEquals(0, LocalSource.naturalCompare("ch2", "ch2"));
    }

    @Test
    void pageBytesReturnsImageBytes() throws Exception {
        Path cbz = tempDir.resolve("ch1.cbz");
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1};
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(cbz))) {
            var e = new java.util.zip.ZipEntry("001.png");
            out.putNextEntry(e);
            out.write(png);
            out.closeEntry();
        }

        WorkEntity work = new WorkEntity();
        work.setId(1L);
        work.setSourceId(LocalSource.ID);
        work.setExternalId("Series");
        work.setTitle("Series");

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(10L);
        chapter.setWorkId(1L);
        chapter.setExternalId("ch1.cbz");
        chapter.setFileRef(cbz.toAbsolutePath().normalize().toString());

        when(works.findById(1L)).thenReturn(Optional.of(work));
        when(chapters.findById(10L)).thenReturn(Optional.of(chapter));

        byte[] bytes = source.pageBytes("10", 0);
        assertArrayEquals(png, bytes);
    }

    @Test
    void pageBytesMissingPageThrowsNotFound() throws Exception {
        Path cbz = tempDir.resolve("ch1.cbz");
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(cbz))) {
            var e = new java.util.zip.ZipEntry("001.png");
            out.putNextEntry(e);
            out.write(new byte[] {1, 2, 3});
            out.closeEntry();
        }

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(10L);
        chapter.setWorkId(1L);
        chapter.setExternalId("ch1.cbz");
        chapter.setFileRef(cbz.toAbsolutePath().normalize().toString());

        WorkEntity work = new WorkEntity();
        work.setId(1L);
        work.setSourceId(LocalSource.ID);
        work.setExternalId("Series");

        when(works.findById(1L)).thenReturn(Optional.of(work));
        when(chapters.findById(10L)).thenReturn(Optional.of(chapter));

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 5));
    }

    @Test
    void pageBytesPathTraversalEntryRejected() throws Exception {
        Path cbz = tempDir.resolve("evil.cbz");
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(cbz))) {
            var e = new java.util.zip.ZipEntry("../../etc/passwd");
            out.putNextEntry(e);
            out.write("data".getBytes());
            out.closeEntry();
        }

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(10L);
        chapter.setWorkId(1L);
        chapter.setExternalId("evil.cbz");
        chapter.setFileRef(cbz.toAbsolutePath().normalize().toString());

        WorkEntity work = new WorkEntity();
        work.setId(1L);
        work.setSourceId(LocalSource.ID);
        work.setExternalId("Series");

        when(works.findById(1L)).thenReturn(Optional.of(work));
        when(chapters.findById(10L)).thenReturn(Optional.of(chapter));

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    @Test
    void pageOutsideLibraryRootRejected() throws Exception {
        Path outside = tempDir.resolveSibling("outside-library.cbz");
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(outside))) {
            var e = new java.util.zip.ZipEntry("001.png");
            out.putNextEntry(e);
            out.write(new byte[] {1, 2, 3});
            out.closeEntry();
        }

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(10L);
        chapter.setWorkId(1L);
        chapter.setExternalId("outside.cbz");
        chapter.setFileRef(outside.toAbsolutePath().normalize().toString());

        WorkEntity work = new WorkEntity();
        work.setId(1L);
        work.setSourceId(LocalSource.ID);
        work.setExternalId("Series");

        when(works.findById(1L)).thenReturn(Optional.of(work));
        when(chapters.findById(10L)).thenReturn(Optional.of(chapter));

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    @Test
    void oversizedPdfFileRejected() throws Exception {
        Path pdf = tempDir.resolve("big.pdf");
        Files.write(pdf, new byte[] {1, 2, 3, 4});
        props.setMaxPdfMb(0);
        stubChapter(pdf, "big.pdf");

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    @Test
    void pdfPageAboveRenderLimitRejected() throws Exception {
        Path pdf = tempDir.resolve("huge.pdf");
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage(new PDRectangle(20000, 20000)));
            doc.save(pdf.toFile());
        }
        stubChapter(pdf, "huge.pdf");

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    @Test
    void oversizedZipEntryRejected() throws Exception {
        Path cbz = tempDir.resolve("ch1.cbz");
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(cbz))) {
            var e = new java.util.zip.ZipEntry("001.png");
            out.putNextEntry(e);
            out.write(new byte[2 * 1024 * 1024]);
            out.closeEntry();
        }
        props.setMaxUnpackedMb(1);
        stubChapter(cbz, "ch1.cbz");

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    @Test
    void symlinkEscapingLibraryRootRejected() throws Exception {
        Path outside = Files.createTempFile("outside-library", ".cbz");
        try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(outside))) {
            var e = new java.util.zip.ZipEntry("001.png");
            out.putNextEntry(e);
            out.write(new byte[] {1, 2, 3});
            out.closeEntry();
        }
        Path link = tempDir.resolve("link.cbz");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (UnsupportedOperationException | java.io.IOException ex) {
            return; // filesystem without symlink support
        }
        stubChapter(link, "link.cbz");

        assertThrows(NotFoundException.class, () -> source.pageBytes("10", 0));
    }

    private void stubChapter(Path file, String externalId) {
        WorkEntity work = new WorkEntity();
        work.setId(1L);
        work.setSourceId(LocalSource.ID);
        work.setExternalId("Series");

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(10L);
        chapter.setWorkId(1L);
        chapter.setExternalId(externalId);
        chapter.setFileRef(file.toAbsolutePath().normalize().toString());

        when(works.findById(1L)).thenReturn(Optional.of(work));
        when(chapters.findById(10L)).thenReturn(Optional.of(chapter));
    }
}
