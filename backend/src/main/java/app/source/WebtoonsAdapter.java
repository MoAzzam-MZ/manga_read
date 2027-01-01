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
 * Webtoons (webtoons.com): the originals/search page lists works, a work's
 * episode list is paginated 10 at a time ({@code ?page=N}), the reader page
 * holds the strip images in {@code #_imageList}.
 */
@Component
public class WebtoonsAdapter extends WebAdapter {

    private static final String BASE = "https://www.webtoons.com";
    private static final Pattern EPISODE = Pattern.compile("[?&]episode_no=(\\d+(?:\\.\\d+)?)");
    private static final Pattern NUM = Pattern.compile("(?:episode|ep\\.?|#)\\s*(\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");

    public WebtoonsAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "webtoons";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        String url = q == null || q.isBlank()
                ? BASE + "/en/originals"
                : BASE + "/en/search?keyword=" + enc(q);
        Document doc = page(url);
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select("a[href*=\"title_no=\"]")) {
            String href = abs(a.attr("href"), BASE + "/");
            if (href == null || href.contains("/challenge/") || found.containsKey(href)) {
                continue;
            }
            Element label = a.selectFirst(".title, .subj");
            String title = clean(label != null && !label.text().isBlank() ? label.text() : a.attr("title"));
            if (title.isEmpty()) {
                continue;
            }
            Element img = a.selectFirst("img");
            String cover = img == null ? null
                    : abs(img.attr("src").isBlank() ? img.attr("data-url") : img.attr("src"), BASE + "/");
            found.put(href, new Source.WorkSummary(href, title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId);
        Element heading = doc.selectFirst("h1.subj, h1");
        if (heading == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, clean(heading.text()),
                og == null ? null : abs(og.attr("content"), workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (int page = 1; page <= 150; page++) {
            String url = workId + (workId.contains("?") ? "&" : "?") + "page=" + page;
            String html;
            try {
                html = text(url);
            } catch (RuntimeException ex) {
                break;
            }
            int before = byNum.size();
            Document doc = org.jsoup.Jsoup.parse(html, url);
            for (Element a : doc.select("a[href], option[value]")) {
                String href = abs(a.attr("href").isBlank() ? a.attr("value") : a.attr("href"), url);
                if (href == null || merged(a.text(), href) == null) {
                    continue;
                }
                Matcher m = EPISODE.matcher(href);
                String label = clean(a.text());
                double n;
                if (m.find()) {
                    n = Double.parseDouble(m.group(1));
                } else {
                    Matcher nm = NUM.matcher(label);
                    if (!nm.find()) {
                        continue;
                    }
                    n = Double.parseDouble(nm.group(1));
                }
                if (!byNum.containsKey(n)) {
                    byNum.put(n, new Source.ChapterSummary(href.split("#")[0], workId, n, label.isEmpty() ? "Episode " + n : label));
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
        for (Element img : doc.select("#_imageList img, .viewer img, #vungdoc img, .vung-doc img, img[data-src]")) {
            String url = abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"), chapterId);
            if (url == null || !IMG.matcher(url.split("[?#]")[0]).find() || seen.put(url, true) != null) {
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

    /** Episode links carry the number in the URL or the text; anything else is a navigation link. */
    private static String merged(String label, String href) {
        if (EPISODE.matcher(href).find() || NUM.matcher(label).find()) {
            return href;
        }
        return null;
    }
}
