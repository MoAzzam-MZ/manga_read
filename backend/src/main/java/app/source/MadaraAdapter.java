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
 * WordPress Madara theme — the Arabic sites in madoxmanga's picker: 3asq,
 * link-manga, mangaleknet, lionzmanga. Work and chapter ids are the site URLs.
 */
@Component
public class MadaraAdapter extends WebAdapter {

    /** {@code mode}: adminAjax = old Madara (chapters posted to wp-admin), otherwise the ajax/chapters endpoint. */
    record Site(String base, String mode) {}

    private static final Map<String, Site> SITES = Map.of(
            "madox-3asq", new Site("https://3asq.online", "paginated"),
            "madox-linkmanga", new Site("https://link-manga.net", "ajaxList"),
            "madox-mangalek", new Site("https://mangaleknet.com", "adminAjax"),
            "madox-lionz", new Site("https://lionzmanga.com", "adminAjax"));

    private static final Pattern IMG = Pattern.compile("(?i)\\.(jpe?g|png|webp|avif|gif)([?#].*)?$");
    private static final Pattern JUNK = Pattern.compile(
            "(?i)(logo|icon|avatar|banner|sprite|favicon|loading|placeholder|spinner|button|social|cover|thumb|/ads?/)");
    private static final Pattern WORK = Pattern.compile("/manga/([^/]+)/?(?:[?#]|$)");
    private static final Pattern NUMBER = Pattern.compile("(\\d+(?:\\.\\d+)?)");

    public MadaraAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "madara";
    }

    private static Site site(String sourceId) {
        Site site = SITES.get(sourceId);
        if (site == null) {
            throw new NotFoundException("Unknown Madara source: " + sourceId);
        }
        return site;
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        Site site = site(sourceId);
        Document doc = page(site.base() + "/?s=" + enc(q) + "&post_type=wp-manga");
        Map<String, Source.WorkSummary> found = new LinkedHashMap<>();
        for (Element a : doc.select(".post-title a, .c-tabs-item__content .post-title a, a[href*=\"/manga/\"]")) {
            String href = abs(a.attr("href"), site.base());
            String slug = slug(href);
            if (slug == null || slug.equals("feed") || found.containsKey(slug)) {
                continue;
            }
            String title = clean(a.attr("title").isBlank() ? a.text() : a.attr("title"));
            if (title.length() < 2) {
                continue;
            }
            Element card = a.closest(".row-eq-height, .c-tabs-item__content, .page-item-detail, .tab-content-wrap");
            Element img = card == null ? null : card.selectFirst("img");
            String cover = img == null ? null : abs(img.attr("data-src").isBlank() ? img.attr("src") : img.attr("data-src"),
                    site.base());
            found.put(slug, new Source.WorkSummary(site.base() + "/manga/" + slug + "/", title, cover));
        }
        return slice(new ArrayList<>(found.values()), page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        Document doc = page(workId);
        Element heading = doc.selectFirst(".post-title h1, h1.entry-title, .post-title h3, .post-title");
        String title = heading == null ? "" : clean(heading.text());
        if (title.isEmpty()) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Element og = doc.selectFirst("meta[property=og:image]");
        String cover = og == null ? null : abs(og.attr("content"), workId);
        return new Source.WorkDetails(workId, sourceId, workId, title, cover);
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        Site site = site(sourceId);
        String work = workId.endsWith("/") ? workId : workId + "/";
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        if ("adminAjax".equals(site.mode())) {
            Document doc = page(work);
            String id = ajaxMangaId(doc);
            if (id != null) {
                post(work, "action=manga_get_chapters&manga=" + id, byNum, workId);
            }
        } else {
            for (int p = 1; p <= 30; p++) {
                int before = byNum.size();
                post(work + "ajax/chapters/?t=" + p, "", byNum, workId);
                if (byNum.size() == before) {
                    break;
                }
            }
        }
        if (byNum.isEmpty()) {
            addChapters(page(work), byNum, workId);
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
        Element area = doc.selectFirst(".reading-content, .read-container, #readerarea, .page-break");
        Element scope = area == null ? doc : (area.closest(".reading-content, .read-container, #readerarea") != null
                ? area.closest(".reading-content, .read-container, #readerarea") : area);
        List<Source.PageRef> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (Element img : scope.select("img.wp-manga-chapter-img, .page-break img, .reading-content img, img")) {
            String url = abs(firstNonBlank(img.attr("data-src"), img.attr("data-lazy-src"), img.attr("src")), chapterId);
            if (url == null || !IMG.matcher(url).find() || JUNK.matcher(fileName(url)).find() || seen.put(url, true) != null) {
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

    private void post(String url, String body, Map<Double, Source.ChapterSummary> byNum, String workId) {
        try {
            String html = new String(http.post(url, body), java.nio.charset.StandardCharsets.UTF_8);
            addChapters(org.jsoup.Jsoup.parse(html, url), byNum, workId);
        } catch (Exception ignored) {
            // a site without that endpoint still lists its chapters in the page
        }
    }

    private void addChapters(Document doc, Map<Double, Source.ChapterSummary> byNum, String workId) {
        for (Element a : doc.select("li.wp-manga-chapter a, .wp-manga-chapter a, .listing-chapters_wrap a")) {
            String href = abs(a.attr("href"), workId);
            if (href == null) {
                continue;
            }
            String text = clean(a.text());
            Matcher m = NUMBER.matcher(text.isEmpty() ? href : text);
            Double num = m.find() ? Double.parseDouble(m.group(1)) : numberFromUrl(href);
            if (num == null || byNum.containsKey(num)) {
                continue;
            }
            String chapterUrl = stripFragment(href);
            byNum.put(num, new Source.ChapterSummary(chapterUrl, workId, num, "الفصل " + num));
        }
    }

    private static Double numberFromUrl(String url) {
        Matcher m = Pattern.compile("/(\\d+(?:\\.\\d+)?)/?(?:[?#]|$)").matcher(url);
        return m.find() ? Double.parseDouble(m.group(1)) : null;
    }

    private static String ajaxMangaId(Document doc) {
        Element holder = doc.selectFirst("#manga-chapters-holder");
        if (holder != null && !holder.attr("data-id").isBlank()) {
            return holder.attr("data-id");
        }
        Element rating = doc.selectFirst(".rating-post-id");
        if (rating != null && !rating.attr("value").isBlank()) {
            return rating.attr("value");
        }
        Matcher m = Pattern.compile("manga_id[\"']?\\s*[:=]\\s*[\"']?(\\d+)").matcher(doc.html());
        return m.find() ? m.group(1) : null;
    }

    private static String slug(String href) {
        if (href == null) {
            return null;
        }
        Matcher m = WORK.matcher(href);
        return m.find() ? m.group(1) : null;
    }

    private static String stripFragment(String url) {
        int i = url.indexOf('#');
        return i < 0 ? url : url.substring(0, i);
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
