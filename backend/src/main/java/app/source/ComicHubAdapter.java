package app.source;

import app.common.exceptions.NotFoundException;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ComicHubFree (comichubfree.com) — western comics. The series page lists its
 * issues, TPB volumes and specials newest-first over several pages; the
 * pictures come from {@code <chapter>/all}.
 */
@Component
public class ComicHubAdapter extends WebAdapter {

    private static final String BASE = "https://comichubfree.com";
    private static final Pattern COMIC = Pattern.compile("/comic/([^/?#]+)");
    private static final Pattern ISSUE = Pattern.compile("(?i)(?:^|-)issue-(\\d+(?:\\.\\d+)?)$");
    private static final Pattern TPB = Pattern.compile("(?i)^tpb-(\\d+)");
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");

    public ComicHubAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "comichub";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        String url = q == null || q.isBlank()
                ? BASE + "/popular-comic?page=" + page
                : BASE + "/search-comic?key=" + enc(q) + "&page=" + page;
        Document doc = page(url);
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element box : doc.select(".cartoon-box")) {
            Element a = box.selectFirst("a[href*=\"/comic/\"]");
            if (a == null) {
                continue;
            }
            String href = abs(a.attr("href"), BASE);
            Matcher m = href == null ? null : COMIC.matcher(href);
            if (m == null || !m.find() || found.containsKey(m.group(1))) {
                continue;
            }
            Element heading = box.selectFirst("h3");
            String title = clean(heading != null ? heading.text()
                    : (!a.attr("title").isBlank() ? a.attr("title") : a.text()));
            if (title.isEmpty()) {
                continue;
            }
            Element img = box.selectFirst("img");
            String cover = img == null ? null : abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"), BASE);
            found.put(m.group(1), new Source.WorkSummary(BASE + "/comic/" + m.group(1), title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId);
        Element h1 = doc.selectFirst(".movie-info h1, .series-info h1, h1");
        if (h1 == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element img = doc.selectFirst(".series-info img, .movie-info img");
        String cover = img != null ? abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"), workId) : null;
        if (cover == null) {
            Element og = doc.selectFirst("meta[property=og:image]");
            cover = og == null ? null : abs(og.attr("content"), workId);
        }
        String title = clean(h1.text()).replaceFirst("(?i)^Read\\s+", "")
                .replaceFirst("(?i)\\s+Comics?\\s+Online(?:\\s+for\\s+Free)?$", "")
                .replaceFirst("(?i)\\s+Comic$", "").trim();
        return new Source.WorkDetails(workId, sourceId, workId, title, cover);
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        Map<String, Entry> entries = new LinkedHashMap<>();
        String next = workId;
        for (int page = 0; next != null && page < 30; page++) {
            Document doc = page(next);
            for (Element a : doc.select(".episode-list a[href], .list-chapter a[href], table a[href]")) {
                String href = abs(a.attr("href"), next);
                // the series page itself is /comic/<slug>; chapters hang below it
                if (href == null || href.matches("https?://[^/]+/comic/[^/]+/?(?:[?#].*)?")
                        || entries.containsKey(href)) {
                    continue;
                }
                String slug = href.split("[?#]")[0].replaceAll("/+$", "");
                slug = slug.substring(slug.lastIndexOf('/') + 1);
                Matcher issue = ISSUE.matcher(slug);
                Matcher tpb = TPB.matcher(slug);
                Double num = null;
                String label;
                if (issue.find()) {
                    num = Double.parseDouble(issue.group(1));
                    label = "العدد " + issue.group(1);
                } else if (tpb.find()) {
                    num = Double.parseDouble(tpb.group(1));
                    label = "المجلد " + tpb.group(1);
                } else {
                    label = clean(a.text().isEmpty() ? slug.replaceAll("[-_]+", " ") : a.text());
                }
                entries.put(href, new Entry(href, label, num));
            }
            Element nx = doc.selectFirst("ul.pagination a[rel=next], .pagination a[rel=next]");
            if (nx == null) {
                for (Element a : doc.select("ul.pagination a, .pagination a")) {
                    if (clean(a.text()).matches("(?i)next|›|»|التالي")) {
                        nx = a;
                        break;
                    }
                }
            }
            next = nx == null ? null : abs(nx.attr("href"), next);
        }
        List<Entry> ordered = new ArrayList<>(entries.values());
        Collections.reverse(ordered);
        boolean numbered = ordered.stream().anyMatch(e -> e.num != null);
        List<Source.ChapterSummary> out = new ArrayList<>();
        double last = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Entry e = ordered.get(i);
            double n;
            if (!numbered) {
                n = i + 1;
            } else if (e.num != null) {
                n = e.num;
                last = n;
            } else {
                n = Math.round((last + 0.01) * 100) / 100.0;
                last = n;
            }
            out.add(new Source.ChapterSummary(e.url, workId, n, e.title));
        }
        out.sort((a, b) -> Double.compare(a.number(), b.number()));
        if (out.isEmpty()) {
            throw missing("chapters for " + workId);
        }
        return out;
    }

    @Override
    public List<Source.PageRef> pages(String sourceId, String chapterId) {
        List<Source.PageRef> out = imageRefs(org.jsoup.Jsoup.parse(text(chapterId + "/all"), chapterId));
        if (out.isEmpty()) {
            out = imageRefs(page(chapterId));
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

    private static List<Source.PageRef> imageRefs(Document doc) {
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Element img : doc.select("img.chapter_img, .chapter-container img, #chapter-container img")) {
            String url = abs((img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src")).trim(), BASE);
            if (url == null || !IMG.matcher(url.split("[?#]")[0]).find() || seen.put(url, true) != null) {
                continue;
            }
            out.add(new Source.PageRef(out.size(), url));
        }
        return out;
    }

    private record Entry(String url, String title, Double num) {}
}
