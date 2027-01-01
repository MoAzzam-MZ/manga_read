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

/** MangaPill (mangapill.com) — plain server-rendered HTML. */
@Component
public class MangaPillAdapter extends WebAdapter {

    private static final String BASE = "https://mangapill.com";
    private static final Pattern SLUG = Pattern.compile("/manga/(\\d+/[^/?#]+)");
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb)");

    public MangaPillAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "mangapill";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        Document doc = page(BASE + "/search?q=" + enc(q));
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href^=\"/manga/\"]")) {
            String href = abs(a.attr("href"), BASE);
            Matcher m = href == null ? null : SLUG.matcher(href);
            if (m == null || !m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element img = a.selectFirst("img");
            Element label = a.selectFirst("div.font-black, .leading-tight");
            String title = clean(img != null && !img.attr("alt").isBlank() ? img.attr("alt")
                    : (label != null ? label.text() : a.text()));
            title = title.replaceFirst("^(.+?)\\s+\\1$", "$1");
            if (title.isEmpty()) {
                continue;
            }
            String cover = img == null ? null : abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"), BASE);
            found.put(m.group(1), new Source.WorkSummary(BASE + "/manga/" + m.group(1), title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId);
        Element h1 = doc.selectFirst("h1");
        if (h1 == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, clean(h1.text()),
                og == null ? null : abs(og.attr("content"), workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        Document doc = page(workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (Element a : doc.select("a[href^=\"/chapters/\"]")) {
            String href = abs(a.attr("href"), workId);
            if (href == null) {
                continue;
            }
            Matcher m = Pattern.compile("([\\d.]+)").matcher(clean(a.text()));
            if (!m.find()) {
                m = Pattern.compile("chapter-([\\d.]+)", Pattern.CASE_INSENSITIVE).matcher(href);
                if (!m.find()) {
                    continue;
                }
            }
            double n = Double.parseDouble(m.group(1));
            if (!byNum.containsKey(n)) {
                byNum.put(n, new Source.ChapterSummary(href, workId, n, "Chapter " + n));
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
        for (Element img : doc.select("picture img, img.js-page, chapter-page img, img[data-src]")) {
            String url = abs((img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src")).trim(), chapterId);
            if (url == null || !IMG.matcher(url.split("[?#]")[0]).find() || JUNK.matcher(fileName(url)).find()
                    || seen.put(url, true) != null) {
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
        return bytes(refs.get(index).url(), chapterId);
    }

    private static String fileName(String url) {
        String path = url.split("[?#]")[0];
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
