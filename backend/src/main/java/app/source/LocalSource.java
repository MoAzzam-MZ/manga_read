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
import java.util.OptionalInt;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import app.common.exceptions.NotFoundException;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;

/**
 * Reads a local library: {@code <root>/<series>/<chapter>.cbz|.pdf} where root is
 * {@code LIBRARY_DIR}. Work and chapter IDs are opaque database IDs assigned at
 * scan time; file paths never appear in JSON. Entries are scanned lazily on first
 * use so a missing library directory doesn't prevent startup.
 */
@Component
public class LocalSource implements Source {

    public static final String ID = "local";

    private final Path root;
    private final WorkRepository works;
    private final ChapterRepository chapters;
    private final SourceProperties props;

    private volatile boolean scanned;

    public LocalSource(WorkRepository works, ChapterRepository chapters, SourceProperties props) {
        this.works = works;
        this.chapters = chapters;
        this.props = props;
        this.root = props.getLibraryDir().toAbsolutePath().normalize();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String type() {
        return "local";
    }

    @Override
    public String name() {
        return "Local";
    }

    private void ensureScanned() {
        if (!scanned) {
            synchronized (this) {
                if (!scanned) {
                    scan();
                    scanned = true;
                }
            }
        }
    }

    void scan() {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (var series = Files.list(root)) {
            series.filter(Files::isDirectory)
                    .filter(this::insideRoot)
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString(), LocalSource::naturalCompare))
                    .forEach(this::registerSeries);
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read library directory: " + ex.getMessage());
        }
    }

    private void registerSeries(Path seriesDir) {
        String seriesName = seriesDir.getFileName().toString();
        WorkEntity work = works.findBySourceIdAndExternalId(ID, seriesName)
                .orElseGet(() -> {
                    WorkEntity entity = new WorkEntity();
                    entity.setSourceId(ID);
                    entity.setExternalId(seriesName);
                    entity.setTitle(seriesName);
                    return works.save(entity);
                });
        try (var files = Files.list(seriesDir)) {
            files.filter(f -> isChapter(f.getFileName().toString()))
                    .filter(this::insideRoot)
                    .sorted(Comparator.comparingInt((Path f) -> chapterNumber(f.getFileName().toString()).orElse(-1))
                            .thenComparing(f -> f.getFileName().toString(), LocalSource::naturalCompare))
                    .forEach(file -> registerChapter(work, file));
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read series " + seriesName + ": " + ex.getMessage());
        }
    }

    private void registerChapter(WorkEntity work, Path file) {
        String fileName = file.getFileName().toString();
        chapters.findByWorkIdAndExternalId(work.getId(), fileName).ifPresentOrElse(existing -> {}, () -> {
            ChapterEntity entity = new ChapterEntity();
            entity.setWorkId(work.getId());
            entity.setExternalId(fileName);
            entity.setNumber((double) chapterNumber(fileName).orElse(0));
            entity.setTitle(stripExtension(fileName));
            entity.setFileRef(file.toAbsolutePath().normalize().toString());
            chapters.save(entity);
        });
    }

    @Override
    public Page<WorkSummary> search(String q, int page, int size) {
        ensureScanned();
        var entities = works.findBySourceIdAndTitleContainingIgnoreCase(ID, q == null ? "" : q,
                PageRequest.of(page, size, Sort.by("title")));
        List<WorkSummary> content = new ArrayList<>();
        for (WorkEntity e : entities.getContent()) {
            content.add(new WorkSummary(String.valueOf(e.getId()), e.getTitle(), e.getCoverUrl()));
        }
        return new Page<>(content, entities.getNumber(), entities.getSize(), entities.getTotalElements());
    }

    @Override
    public WorkDetails details(String workId) {
        ensureScanned();
        WorkEntity entity = works.findById(Long.valueOf(workId))
                .filter(e -> ID.equals(e.getSourceId()))
                .orElseThrow(() -> new NotFoundException("Unknown work: " + workId));
        return new WorkDetails(String.valueOf(entity.getId()), entity.getSourceId(), entity.getExternalId(),
                entity.getTitle(), entity.getCoverUrl());
    }

    @Override
    public List<ChapterSummary> chapters(String workId) {
        ensureScanned();
        Long id = Long.valueOf(workId);
        if (!works.existsById(id)) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        List<ChapterSummary> out = new ArrayList<>();
        for (ChapterEntity e : chapters.findByWorkIdOrderByNumberAsc(id)) {
            out.add(new ChapterSummary(String.valueOf(e.getId()), String.valueOf(e.getWorkId()), e.getNumber(),
                    e.getTitle()));
        }
        return out;
    }

    @Override
    public List<PageRef> pages(String chapterId) {
        ensureScanned();
        ChapterEntity entity = chapter(chapterId);
        Path file = Path.of(entity.getFileRef());
        validateInside(file);
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".pdf")) {
            return pdfPages(file, chapterId);
        }
        return zipPages(file, chapterId);
    }

    @Override
    public byte[] pageBytes(String chapterId, int index) {
        ensureScanned();
        ChapterEntity entity = chapter(chapterId);
        Path file = Path.of(entity.getFileRef());
        validateInside(file);
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".pdf")) {
            return renderPdfPage(file, index);
        }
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
                throw new NotFoundException("Page " + index + " not found in chapter " + chapterId);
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

    @Override
    public Source.PageRef openPage(String chapterId, int index) {
        ensureScanned();
        chapter(chapterId);
        List<PageRef> pages = pages(chapterId);
        if (index < 0 || index >= pages.size()) {
            throw new NotFoundException("Page " + index + " not found in chapter " + chapterId);
        }
        return pages.get(index);
    }

    private ChapterEntity chapter(String chapterId) {
        Long id = Long.valueOf(chapterId);
        return chapters.findById(id).flatMap(entity ->
                works.findById(entity.getWorkId()).filter(work -> ID.equals(work.getSourceId())).map(work -> entity))
                .orElseThrow(() -> new NotFoundException("Unknown chapter: " + chapterId));
    }

    private List<PageRef> zipPages(Path file, String chapterId) {
        List<PageRef> pages = new ArrayList<>();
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

    private List<PageRef> pdfPages(Path file, String chapterId) {
        List<PageRef> pages = new ArrayList<>();
        checkPdfSize(file);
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

    private byte[] renderPdfPage(Path file, int index) {
        checkPdfSize(file);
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

    private void checkPdfSize(Path file) {
        try {
            if (Files.size(file) > props.getMaxPdfMb() * 1024L * 1024L) {
                throw new NotFoundException("PDF exceeds size limit");
            }
        } catch (IOException ex) {
            throw new NotFoundException("Cannot read PDF");
        }
    }

    private static boolean isChapter(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".cbz") || lower.endsWith(".pdf");
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp");
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static OptionalInt chapterNumber(String name) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            } else if (!digits.isEmpty()) {
                break;
            }
        }
        return digits.isEmpty() ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(digits.toString()));
    }

    /**
     * Digit-aware comparison so "ch2" sorts before "ch10".
     */
    static int naturalCompare(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int na = 0, nb = 0;
                while (i < a.length() && Character.isDigit(a.charAt(i))) {
                    na = na * 10 + (a.charAt(i) - '0');
                    i++;
                }
                while (j < b.length() && Character.isDigit(b.charAt(j))) {
                    nb = nb * 10 + (b.charAt(j) - '0');
                    j++;
                }
                if (na != nb) {
                    return Integer.compare(na, nb);
                }
            } else {
                if (ca != cb) {
                    return Character.compare(ca, cb);
                }
                i++;
                j++;
            }
        }
        return Integer.compare(a.length(), b.length());
    }

    private static boolean safeEntry(String name) {
        Path p = Path.of(name).normalize();
        return !p.isAbsolute() && !p.toString().startsWith("..");
    }

    private void validateInside(Path file) {
        Path target;
        try {
            target = file.toRealPath();
        } catch (IOException ex) {
            throw new NotFoundException("Chapter file not found");
        }
        Path realRoot;
        try {
            realRoot = root.toRealPath();
        } catch (IOException ex) {
            throw new NotFoundException("Library directory is unavailable");
        }
        if (!target.startsWith(realRoot)) {
            throw new NotFoundException("File escapes library root");
        }
    }

    private boolean insideRoot(Path file) {
        try {
            validateInside(file);
            return true;
        } catch (NotFoundException ex) {
            return false;
        }
    }
}
