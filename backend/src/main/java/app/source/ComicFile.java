package app.source;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;

import app.common.exceptions.NotFoundException;

/**
 * Page access for one CBZ or PDF file, shared by {@link LocalSource} and
 * {@link ArchiveSource}. Both apply the same zip/pdf size limits from
 * {@link SourceProperties}.
 */
final class ComicFile {

    private ComicFile() {
    }

    static List<Source.PageRef> pages(Path file, String chapterId, SourceProperties props) {
        if (isPdf(file)) {
            return pdfPages(file, chapterId, props);
        }
        return zipPages(file, chapterId, props);
    }

    static byte[] pageBytes(Path file, int index, SourceProperties props) {
        if (isPdf(file)) {
            return renderPdfPage(file, index, props);
        }
        return zipPageBytes(file, index, props);
    }

    private static boolean isPdf(Path file) {
        return file.getFileName().toString().toLowerCase().endsWith(".pdf");
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp");
    }

    private static boolean safeEntry(String name) {
        Path p = Path.of(name).normalize();
        return !p.isAbsolute() && !p.toString().startsWith("..");
    }

    private static List<Source.PageRef> zipPages(Path file, String chapterId, SourceProperties props) {
        List<Source.PageRef> pages = new ArrayList<>();
        long unpacked = 0;
        int count = 0;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> entries = new ArrayList<>();
            for (var entry : Collections.list(zip.entries())) {
                if (!safeEntry(entry.getName())) {
                    throw new NotFoundException("Unsafe zip entry " + entry.getName());
                }
                entries.add(entry);
                unpacked += entry.getSize();
                count++;
            }
            if (count > props.getMaxZipEntries()) {
                throw new NotFoundException("Too many zip entries");
            }
            if (unpacked > props.getMaxUnpackedMb() * 1024L * 1024L) {
                throw new NotFoundException("Zip unpacked size too large");
            }
            entries.stream()
                    .filter(e -> isImage(e.getName()))
                    .sorted(Comparator.comparing(ZipEntry::getName, LocalSource::naturalCompare))
                    .forEach(e -> pages.add(new Source.PageRef(pages.size(),
                            "/chapters/" + chapterId + "/pages/" + pages.size())));
        } catch (NotFoundException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read chapter file: " + ex.getMessage());
        }
        return pages;
    }

    private static byte[] zipPageBytes(Path file, int index, SourceProperties props) {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> images = new ArrayList<>();
            long unpacked = 0;
            int count = 0;
            for (var entry : Collections.list(zip.entries())) {
                if (!safeEntry(entry.getName())) {
                    throw new NotFoundException("Unsafe zip entry " + entry.getName());
                }
                unpacked += entry.getSize();
                count++;
                if (count > props.getMaxZipEntries() || unpacked > props.getMaxUnpackedMb() * 1024L * 1024L) {
                    throw new NotFoundException("Zip exceeds entry or size limits");
                }
                if (isImage(entry.getName())) {
                    images.add(entry);
                }
            }
            images.sort(Comparator.comparing(ZipEntry::getName, LocalSource::naturalCompare));
            if (index < 0 || index >= images.size()) {
                throw new NotFoundException("Page " + index + " not found in chapter");
            }
            ZipEntry entry = images.get(index);
            long cap = props.getMaxUnpackedMb() * 1024L * 1024L;
            if (entry.getSize() > cap) {
                throw new NotFoundException("Zip entry exceeds size limit");
            }
            try (var in = zip.getInputStream(entry)) {
                // reject oversized entries rather than silently truncating the page
                byte[] bytes = in.readNBytes((int) Math.min(cap + 1, Integer.MAX_VALUE - 1));
                if (bytes.length > cap) {
                    throw new NotFoundException("Zip entry exceeds size limit");
                }
                return bytes;
            }
        } catch (NotFoundException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read page " + index + ": " + ex.getMessage());
        }
    }

    private static List<Source.PageRef> pdfPages(Path file, String chapterId, SourceProperties props) {
        List<Source.PageRef> pages = new ArrayList<>();
        checkPdfSize(file, props);
        try (PDDocument doc = Loader.loadPDF(Files.readAllBytes(file))) {
            int count = doc.getNumberOfPages();
            for (int i = 0; i < count; i++) {
                pages.add(new Source.PageRef(i, "/chapters/" + chapterId + "/pages/" + i));
            }
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read PDF: " + ex.getMessage());
        }
        return pages;
    }

    private static byte[] renderPdfPage(Path file, int index, SourceProperties props) {
        checkPdfSize(file, props);
        try (PDDocument doc = Loader.loadPDF(Files.readAllBytes(file))) {
            int count = doc.getNumberOfPages();
            if (index < 0 || index >= count) {
                throw new NotFoundException("PDF page " + index + " not found");
            }
            var box = doc.getPage(index).getMediaBox();
            if (box.getWidth() > props.getMaxPdfRenderSide() || box.getHeight() > props.getMaxPdfRenderSide()) {
                throw new NotFoundException("PDF page " + index + " exceeds render size limit");
            }
            BufferedImage img = new PDFRenderer(doc).renderImage(index, 1.0f);
            try (var out = new ByteArrayOutputStream()) {
                ImageIO.write(img, "png", out);
                return out.toByteArray();
            }
        } catch (NotFoundException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new NotFoundException("Cannot render PDF page " + index + ": " + ex.getMessage());
        }
    }

    private static void checkPdfSize(Path file, SourceProperties props) {
        try {
            if (Files.size(file) > props.getMaxPdfMb() * 1024L * 1024L) {
                throw new NotFoundException("PDF exceeds size limit");
            }
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read PDF");
        }
    }
}
