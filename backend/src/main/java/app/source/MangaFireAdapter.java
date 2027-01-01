package app.source;

import app.common.exceptions.NotFoundException;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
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
 * MangaFire (mangafire.to) — its 2026 JSON API ({@code /api/titles},
 * {@code /api/titles/{id}/chapters}, {@code /api/chapters/{id}}), with the
 * HTML pages as a fallback when the API is not reachable.
 */
@Component
public class MangaFireAdapter extends WebAdapter {

    private static final String BASE = "https://mangafire.to";
    private static final Pattern TITLE = Pattern.compile("mangafire\\.to/(?:title|manga)/([^/?#]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHAP_ID = Pattern.compile("/chapter/(\\d+)");
    private static final Pattern CDN = Pattern.compile(
            "https?://[^\"'\\s\\\\<>]*mfcdn\\.(?:nl|cc)/[^\"'\\s\\\\<>]+?\\.(?:jpe?g|png|webp|avif)(?:\\?[^\"'\\s\\\\<>]*)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");

    public MangaFireAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "mangafire";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        List<Source.WorkSummary> out = new ArrayList<>();
        try {
            String url = q == null || q.isBlank()
                    ? BASE + "/api/titles?order[views_7d]=desc&page=" + page
                    : BASE + "/api/titles?keyword=" + enc(q) + "&page=" + page;
            JSONObject root = json(url);
            for (JSONObject it : objects(root.containsKey("items") ? root.get("items") : root.get("data"))) {
                String title = str(it, "title", "");
                if (title.isEmpty()) {
                    continue;
                }
                JSONObject poster = object(it.get("poster"));
                String cover = str(poster, "medium", str(poster, "large", null));
                out.add(new Source.WorkSummary(BASE + "/title/" + str(it, "id", ""), title, cover));
            }
        } catch (RuntimeException ignored) {
            // the HTML filter page below
        }
        if (out.isEmpty()) {
            Document doc = page(BASE + (q == null || q.isBlank()
                    ? "/filter?sort=most_viewed&page=" + page
                    : "/filter?keyword=" + enc(q) + "&page=" + page), BASE + "/");
            Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
            for (Element a : doc.select("a[href*=\"/title/\"]")) {
                String href = abs(a.attr("href"), BASE);
                Matcher m = href == null ? null : TITLE.matcher(href);
                if (m == null || !m.find() || found.containsKey(m.group(1))) {
                    continue;
                }
                Element img = a.selectFirst("img");
                String title = clean(!a.attr("title").isBlank() ? a.attr("title")
                        : (img != null && !img.attr("alt").isBlank() ? img.attr("alt") : a.text()));
                if (title.length() < 2) {
                    continue;
                }
                String cover = img == null ? null : abs(img.attr("src").isBlank() ? img.attr("data-src") : img.attr("src"), BASE);
                found.put(m.group(1), new Source.WorkSummary(BASE + "/title/" + m.group(1), title, cover));
            }
            out = new ArrayList<>(found.values());
        }
        return slice(out, page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        String mangaId = mangaId(workId);
        try {
            JSONObject root = json(BASE + "/api/titles/" + enc(mangaId));
            JSONObject data = object(root.get("data"));
            if (data.isEmpty()) {
                data = root;
            }
            String title = str(data, "title", "");
            if (!title.isEmpty()) {
                JSONObject poster = object(data.get("poster"));
                return new Source.WorkDetails(workId, sourceId, workId, title, str(poster, "large", str(poster, "medium", null)));
            }
        } catch (RuntimeException ignored) {
            // fall through to the HTML page
        }
        Document doc = page(workId, BASE + "/");
        Element h1 = doc.selectFirst("h1, .info h1");
        if (h1 == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        return new Source.WorkDetails(workId, sourceId, workId, clean(h1.text()),
                og == null ? null : abs(og.attr("content"), workId));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        String mangaId = mangaId(workId);
        String slug = titleSegment(workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        try {
            JSONObject first = json(BASE + "/api/titles/" + enc(mangaId)
                    + "/chapters?language=en&sort=number&order=desc&limit=200&page=1");
            addChapters(byNum, objects(first.get("items")), slug, workId);
            boolean more = Boolean.TRUE.equals(object(first.get("meta")).get("hasNext"));
            for (int page = 2; more && page <= 5; page++) {
                JSONObject next = json(BASE + "/api/titles/" + enc(mangaId)
                        + "/chapters?language=en&sort=number&order=desc&limit=200&page=" + page);
                List<JSONObject> items = objects(next.get("items"));
                if (items.isEmpty()) {
                    break;
                }
                addChapters(byNum, items, slug, workId);
            }
        } catch (RuntimeException ignored) {
            // the HTML page below
        }
        if (byNum.isEmpty()) {
            Document doc = page(workId, BASE + "/");
            for (Element a : doc.select("a[href*=\"/chapter/\"], a[href*=\"/read/\"]")) {
                String href = abs(a.attr("href"), workId);
                if (href == null) {
                    continue;
                }
                Matcher m = Pattern.compile("(?:chapter|ch\\.?)\\s*(\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE)
                        .matcher(clean(a.text()) + " " + href);
                if (!m.find()) {
                    continue;
                }
                double n = Double.parseDouble(m.group(1));
                byNum.putIfAbsent(n, new Source.ChapterSummary(href.split("#")[0], workId, n, "Chapter " + n));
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
        Matcher id = CHAP_ID.matcher(chapterId);
        if (id.find()) {
            try {
                JSONObject root = json(BASE + "/api/chapters/" + enc(id.group(1)));
                Object pagesArr = root.containsKey("pages") ? root.get("pages") : object(root.get("data")).get("pages");
                List<Source.PageRef> out = pageRefs(pagesArr);
                if (!out.isEmpty()) {
                    return out;
                }
            } catch (RuntimeException ignored) {
                // HTML fallback below
            }
        }
        String html = text(chapterId, BASE + "/");
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        Matcher m = CDN.matcher(html);
        while (m.find()) {
            String url = m.group();
            if (!url.matches("(?i).*(logo|avatar|icon).*") && seen.put(url, true) == null) {
                out.add(new Source.PageRef(out.size(), url));
            }
        }
        if (out.size() < 2) {
            out.clear();
            Document doc = org.jsoup.Jsoup.parse(html, chapterId);
            for (Element img : doc.select("img")) {
                String url = abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"), chapterId);
                if (url != null && IMG.matcher(url.split("[?#]")[0]).find() && seen.put(url, true) == null) {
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

    private void addChapters(Map<Double, Source.ChapterSummary> byNum, List<JSONObject> items, String slug,
                             String workId) {
        for (JSONObject item : items) {
            double n = number(item.get("number"), Double.NaN);
            String cid = str(item, "id", str(item, "url", ""));
            if (Double.isNaN(n) || cid.isEmpty() || byNum.containsKey(n)) {
                continue;
            }
            String url = cid.startsWith("http") ? cid : cid.startsWith("/") ? BASE + cid : BASE + "/title/" + slug + "/chapter/" + cid;
            byNum.put(n, new Source.ChapterSummary(url, workId, n, "Chapter " + n));
        }
    }

    private static List<Source.PageRef> pageRefs(Object pagesArr) {
        List<Source.PageRef> out = new ArrayList<>();
        if (pagesArr instanceof JSONArray list) {
            for (Object page : list) {
                String url = page instanceof String s ? s : str(object(page), "url");
                if (url != null && !url.isBlank()) {
                    out.add(new Source.PageRef(out.size(), url));
                }
            }
        }
        return out;
    }

    /** {@code /title/dkw-one-piece} → {@code dkw}; {@code /manga/one-piece.dkw} → {@code dkw}. */
    private static String mangaId(String workId) {
        String seg = titleSegment(workId);
        if (seg.contains(".")) {
            return seg.substring(seg.lastIndexOf('.') + 1);
        }
        int dash = seg.indexOf('-');
        return dash > 0 ? seg.substring(0, dash) : seg;
    }

    private static String titleSegment(String workId) {
        Matcher m = TITLE.matcher(workId);
        return m.find() ? m.group(1) : workId.replaceAll("[?#].*", "").replaceAll(".*/", "");
    }
}
