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
 * TeamX (olympustaff.com) — custom Arabic reader, already Arabic. Search hits
 * an AJAX endpoint; the series page lists its chapters ~40 at a time
 * ({@code ?page=N}); the pictures are server-rendered on the cdn host.
 */
@Component
public class TeamXAdapter extends WebAdapter {

    private static final String BASE = "https://olympustaff.com";
    private static final Pattern SLUG = Pattern.compile("/series/([^/?#]+)");
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb)");

    public TeamXAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "teamx";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        Document doc = page(BASE + "/ajax/search?keyword=" + enc(q));
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/series/\"]")) {
            String href = abs(a.attr("href"), BASE);
            Matcher m = href == null ? null : Pattern.compile("/series/([^/?#]+)/?$").matcher(href);
            if (m == null || !m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element img = a.selectFirst("img");
            Element heading = a.selectFirst("h4, h3, .font-bold, .font-semibold");
            String title = clean(heading != null ? heading.text()
                    : (img != null && !img.attr("alt").isBlank() ? img.attr("alt") : a.text()));
            if (title.isEmpty()) {
                continue;
            }
            String cover = img == null ? null : abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), BASE);
            found.put(m.group(1), new Source.WorkSummary(BASE + "/series/" + m.group(1), title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        String slug = slug(workId);
        Document doc = page(BASE + "/series/" + slug);
        Element h1 = doc.selectFirst("h1, .series-title, .text-2xl");
        if (h1 == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, clean(h1.text()),
                og == null ? null : abs(og.attr("content"), BASE));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        String slug = slug(workId);
        Pattern chapter = Pattern.compile("/series/" + Pattern.quote(slug) + "/([\\d.]+)(?:[?#]|$)",
                Pattern.CASE_INSENSITIVE);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (int page = 1; page <= 200; page++) {
            String html;
            try {
                html = text(BASE + "/series/" + slug + "?page=" + page);
            } catch (RuntimeException ex) {
                break;
            }
            Document doc = org.jsoup.Jsoup.parse(html, BASE);
            int before = byNum.size();
            for (Element a : doc.select("a[href*=\"/series/\"]")) {
                String href = abs(a.attr("href"), BASE);
                if (href == null) {
                    continue;
                }
                Matcher m = chapter.matcher(href);
                if (!m.find()) {
                    continue;
                }
                double n = Double.parseDouble(m.group(1));
                if (!byNum.containsKey(n)) {
                    byNum.put(n, new Source.ChapterSummary(href.split("#")[0], workId, n, "الفصل " + n));
                }
            }
            if (byNum.size() == before) {
                break;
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
        Document doc = page(chapterId);
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Element img : doc.select("img")) {
            String url = abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), chapterId);
            if (url == null || !url.matches("(?i).*//cdn\\.[^/]+/uploads/.*") || !IMG.matcher(url.split("[?#]")[0]).find()
                    || JUNK.matcher(url.substring(url.lastIndexOf('/') + 1)).find() || seen.put(url, true) != null) {
                continue;
            }
            out.add(new Source.PageRef(out.size(), url));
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

    private static String slug(String workId) {
        Matcher m = SLUG.matcher(workId);
        return m.find() ? m.group(1) : workId;
    }
}
