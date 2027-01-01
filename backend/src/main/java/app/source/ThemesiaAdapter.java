package app.source;

import net.minidev.json.JSONArray;
import net.minidev.json.parser.JSONParser;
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
 * WordPress MangaThemesia theme (LavaScans, lavascans.com): work at
 * {@code /manga/<slug>/}, chapters at {@code /<slug>-chapter-N/}, pictures in
 * the page's {@code ts_reader.run({sources:[{images:[...]}]})} block.
 */
@Component
public class ThemesiaAdapter extends WebAdapter {

    private static final Map<String, String> SITES = Map.of("madox-lava", "https://lavascans.com");
    private static final Pattern SLUG = Pattern.compile("/manga/([^/?#]+)");
    private static final Pattern IMAGES = Pattern.compile("\"images\"\\s*:\\s*(\\[[^\\]]*\\])");
    private static final Pattern CHAPTER = Pattern.compile("chapter[-/]?([\\d.]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb)");

    public ThemesiaAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "themesia";
    }

    private static String base(String sourceId) {
        String base = SITES.get(sourceId);
        if (base == null) {
            throw new app.common.exceptions.NotFoundException("Unknown MangaThemesia source: " + sourceId);
        }
        return base;
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        String base = base(sourceId);
        Document doc = page(base + "/?s=" + enc(q));
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/manga/\"]")) {
            String href = abs(a.attr("href"), base);
            if (href == null) {
                continue;
            }
            Matcher m = SLUG.matcher(href);
            if (!m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element img = a.selectFirst("img");
            if (img == null) {
                Element card = a.closest(".bs, .bsx, .utao, article, .listupd > div");
                img = card == null ? null : card.selectFirst("img");
            }
            String title = clean(a.attr("title").isBlank()
                    ? (img != null && !img.attr("alt").isBlank() ? img.attr("alt") : a.text()) : a.attr("title"));
            if (title.length() < 2) {
                continue;
            }
            String cover = img == null ? null : abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"),
                    base);
            found.put(m.group(1), new Source.WorkSummary(base + "/manga/" + m.group(1) + "/", title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId);
        Element heading = doc.selectFirst("h1.entry-title, .seriestucontent h1, h1");
        String title = heading == null ? "" : clean(heading.text());
        if (title.isEmpty()) {
            throw new app.common.exceptions.NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, title, og == null ? null : abs(og.attr("content"), workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        Document doc = page(workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=chapter], #chapterlist a, .eplister a")) {
            String href = abs(a.attr("href"), workId);
            if (href == null) {
                continue;
            }
            Matcher m = CHAPTER.matcher(href);
            if (!m.find()) {
                continue;
            }
            double n = Double.parseDouble(m.group(1));
            if (byNum.containsKey(n)) {
                continue;
            }
            byNum.put(n, new Source.ChapterSummary(href.split("#")[0], workId, n, "الفصل " + n));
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
        String html = text(chapterId);
        List<String> urls = new ArrayList<>();
        Matcher m = IMAGES.matcher(html);
        while (m.find()) {
            try {
                for (Object o : (JSONArray) new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(m.group(1))) {
                    if (o != null) {
                        urls.add(o.toString());
                    }
                }
            } catch (Exception ignored) {
                // a malformed images block is skipped, the next match may work
            }
        }
        if (urls.isEmpty()) {
            Document doc = org.jsoup.Jsoup.parse(html, chapterId);
            Element area = doc.selectFirst("#readerarea, .reading-content");
            for (Element img : (area == null ? doc : area).select("img")) {
                urls.add(firstNonBlank(img.attr("data-src"), img.attr("data-lazy-src"), img.attr("src")));
            }
        }
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (String raw : urls) {
            String url = abs(raw, chapterId);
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
            throw new app.common.exceptions.NotFoundException("No page " + index + " in " + chapterId);
        }
        return bytes(refs.get(index).url(), base(sourceId) + "/");
    }

    private static String fileName(String url) {
        String path = url.split("[?#]")[0];
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }
}
