package app.source;

import app.common.exceptions.NotFoundException;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Asura Scans (asurascans.com): plain HTML cards for browse/search, chapter
 * links on the series page, page images on the cdn (or in the raw HTML).
 */
@Component
public class AsuraAdapter extends WebAdapter {

    private static final String BASE = "https://asurascans.com";
    private static final Pattern SLUG = Pattern.compile("/(?:comics|series)/([^/?#]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHAPTER = Pattern.compile("/chapter/(\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CDN = Pattern.compile(
            "https?://(?:cdn\\.asurascans\\.com/asura-images/chapters|gg\\.asuracomic\\.net/storage/media/\\d+)/"
                    + "[^\\s\"'\\\\<>]+?\\.(?:webp|jpe?g|png|avif)(?:\\?v=\\d+)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb|/ads?/)");

    public AsuraAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "asura";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        String url = BASE + "/browse/comics?page=" + page
                + (q == null || q.isBlank() ? "" : "&search=" + enc(q));
        Document doc = page(url, BASE + "/");
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/comics/\"], a[href*=\"/series/\"]")) {
            String href = abs(a.attr("href"), BASE);
            if (href == null || href.matches("(?i).*/chapter/.*") || href.matches("(?i).*/browse/comics.*")) {
                continue;
            }
            Matcher m = SLUG.matcher(href);
            if (!m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element card = a.closest("div, li, article");
            Element img = a.selectFirst("img");
            if (img == null && card != null) {
                img = card.selectFirst("img");
            }
            Element heading = a.selectFirst("h3, h2, span.font-bold, .font-semibold");
            String raw = clean(!a.attr("title").isBlank() ? a.attr("title")
                    : (img != null && !img.attr("alt").isBlank() ? img.attr("alt")
                    : (heading != null ? heading.text() : a.text())));
            String title = clean(raw.replaceFirst("^\\d+\\.\\d+\\s*", "")
                    .replaceFirst("\\s*\\d+\\s*(?:Chs?\\.?|Chapters?)\\s*(?:ongoing|completed|hiatus|dropped|season end)?.*$",
                            "")
                    .replaceAll("(?i)\\bBookmark\\b", ""));
            if (title.length() < 2 || title.matches("(?i)^(comics|browse|home|read)$")) {
                continue;
            }
            String cover = img == null ? null : abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), BASE);
            found.put(m.group(1), new Source.WorkSummary(href.split("\\?")[0], title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId, BASE + "/");
        Element h1 = doc.selectFirst("h1, h3.text-xl, span.text-xl.font-bold");
        if (h1 == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, clean(h1.text()),
                og == null ? null : abs(og.attr("content"), workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        String html = text(workId, BASE + "/");
        Document doc = org.jsoup.Jsoup.parse(html, workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/chapter/\"]")) {
            if (a.selectFirst("svg.lucide-lock, .premium-badge") != null
                    || a.className().matches("(?i).*premium.*")) {
                continue;
            }
            String href = abs(a.attr("href"), workId);
            if (href == null) {
                continue;
            }
            Matcher m = CHAPTER.matcher(href);
            if (!m.find()) {
                m = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(clean(a.text()));
                if (!m.find()) {
                    continue;
                }
            }
            double n = Double.parseDouble(m.group(1));
            if (!byNum.containsKey(n)) {
                byNum.put(n, new Source.ChapterSummary(href.split("#")[0], workId, n, "Chapter " + n));
            }
        }
        if (byNum.isEmpty()) {
            Matcher m = CHAPTER.matcher(html);
            while (m.find()) {
                double n = Double.parseDouble(m.group(1));
                if (!byNum.containsKey(n)) {
                    String prefix = workId.replaceAll("/+$", "");
                    String href = prefix.contains("/comics/") || prefix.contains("/series/")
                            ? prefix + "/chapter/" + m.group(1)
                            : null;
                    if (href != null) {
                        byNum.put(n, new Source.ChapterSummary(href, workId, n, "Chapter " + n));
                    }
                }
            }
        }
        if (byNum.isEmpty()) {
            throw missing("chapters for " + workId);
        }
        List<Source.ChapterSummary> out = new ArrayList<>(byNum.values());
        out.sort((a, b) -> Double.compare(a.number(), b.number()));
        return out;
    }

    @Override
    public List<Source.PageRef> pages(String sourceId, String chapterId) {
        String html = text(chapterId, BASE + "/");
        Document doc = org.jsoup.Jsoup.parse(html, chapterId);
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Element img : doc.select("img[alt*=Page], main img")) {
            String url = abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), chapterId);
            if (url != null && IMG.matcher(url.split("[?#]")[0]).find() && !JUNK.matcher(fileName(url)).find()
                    && seen.put(url, true) == null) {
                out.add(new Source.PageRef(out.size(), url));
            }
        }
        if (out.size() < 2) {
            out.clear();
            seen.clear();
            Matcher m = CDN.matcher(html);
            while (m.find()) {
                String url = m.group();
                if (seen.put(url, true) == null) {
                    out.add(new Source.PageRef(out.size(), url));
                }
            }
        }
        if (out.isEmpty()) {
            throw missing("pages at " + chapterId);
        }
        return out;
    }

    @Override
    public byte[] pageBytes(String sourceId, String chapterId, int index) {
        List<Source.PageRef> refs = pages(sourceId, chapterId);
        if (index < 0 || index >= refs.size()) {
            throw new NotFoundException("No page " + index + " in " + chapterId);
        }
        return bytes(refs.get(index).url(), BASE + "/");
    }

    private static String fileName(String url) {
        String path = url.split("[?#]")[0];
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
