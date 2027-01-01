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
 * Weeb Central (weebcentral.com): search is an HTML fragment endpoint, the full
 * chapter list has its own page, the page images an {@code /images} endpoint.
 */
@Component
public class WeebCentralAdapter extends WebAdapter {

    private static final String BASE = "https://weebcentral.com";
    private static final Pattern SERIES = Pattern.compile("weebcentral\\.com/series/([A-Z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHAP = Pattern.compile("weebcentral\\.com/chapters/([A-Z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb)");

    public WeebCentralAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "weebcentral";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        int limit = Math.max(1, Math.min(size, 100));
        String url = BASE + "/search/data?limit=" + limit + "&offset=" + (long) page * limit
                + (q == null || q.isBlank()
                    ? "&sort=Popularity&order=Descending&official=Any&anime=Any&adult=False&display_mode=Full+Display"
                    : "&text=" + enc(q)
                        + "&sort=Best+Match&order=Descending&official=Any&anime=Any&adult=False&display_mode=Full+Display");
        Document doc = page(url, BASE + "/");
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/series/\"]")) {
            String href = abs(a.attr("href"), BASE);
            Matcher m = href == null ? null : SERIES.matcher(href);
            if (m == null || !m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element container = a.closest("article, li, div");
            Element img = container == null ? null : container.selectFirst("img");
            String alt = img == null ? "" : clean(img.attr("alt").replaceFirst("(?i)\\s+cover$", ""));
            Element label = container == null ? null : container.selectFirst(".text-ellipsis, .font-semibold, h2, h3");
            String textTitle = clean(label != null ? label.text()
                    : (!a.attr("title").isBlank() ? a.attr("title") : a.text()));
            String title = alt.length() > 1 ? alt : textTitle;
            if (title.length() < 2) {
                continue;
            }
            String cover = img == null ? null : abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), BASE);
            found.put(m.group(1), new Source.WorkSummary(BASE + "/series/" + m.group(1), title, cover));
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
        String listUrl = workId.replaceAll("/+$", "") + "/full-chapter-list";
        Document doc = page(listUrl, workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"/chapters/\"]")) {
            String href = abs(a.attr("href"), BASE);
            if (href == null) {
                continue;
            }
            String label = clean(a.text());
            Matcher m = Pattern.compile("(?i)chapter\\s*#?\\s*(\\d+(?:\\.\\d+)?)").matcher(label);
            if (!m.find()) {
                m = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(label);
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
            throw missing("chapters for " + workId);
        }
        List<Source.ChapterSummary> out = new ArrayList<>(byNum.values());
        out.sort((a, b) -> Double.compare(a.number(), b.number()));
        return out;
    }

    @Override
    public List<Source.PageRef> pages(String sourceId, String chapterId) {
        Matcher m = CHAP.matcher(chapterId);
        if (m.find()) {
            try {
                Document doc = page(BASE + "/chapters/" + m.group(1)
                        + "/images?is_prev=False&current_page=1&reading_style=long_strip", chapterId);
                List<Source.PageRef> fromApi = imageRefs(doc);
                if (!fromApi.isEmpty()) {
                    return fromApi;
                }
            } catch (RuntimeException ignored) {
                // fall through to the chapter page
            }
        }
        List<Source.PageRef> fromPage = imageRefs(page(chapterId));
        if (fromPage.isEmpty()) {
            throw missing("pages at " + chapterId);
        }
        return fromPage;
    }

    @Override
    public byte[] pageBytes(String sourceId, String chapterId, int index) {
        List<Source.PageRef> refs = pages(sourceId, chapterId);
        if (index < 0 || index >= refs.size()) {
            throw new NotFoundException("No page " + index + " in " + chapterId);
        }
        return bytes(refs.get(index).url(), chapterId);
    }

    private static List<Source.PageRef> imageRefs(Document doc) {
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Element img : doc.select("img")) {
            String url = abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), BASE + "/");
            if (url == null || !IMG.matcher(url.split("[?#]")[0]).find() || JUNK.matcher(fileName(url)).find()
                    || seen.put(url, true) != null) {
                continue;
            }
            out.add(new Source.PageRef(out.size(), url));
        }
        return out;
    }

    private static String fileName(String url) {
        String path = url.split("[?#]")[0];
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
