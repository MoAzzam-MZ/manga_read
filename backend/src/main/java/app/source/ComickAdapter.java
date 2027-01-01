package app.source;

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
 * Comick (comick.art): JSON API for search and the chapter list; the chapter's
 * page images sit in the {@code #sv-data} block of its HTML page.
 */
@Component
public class ComickAdapter extends WebAdapter {

    private static final String BASE = "https://comick.art";
    private static final Pattern SLUG = Pattern.compile("comick\\.[a-z]+/comic/([^/?#]+)");

    public ComickAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "comick";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        JSONObject root = json(BASE + "/api/search?q=" + enc(q) + "&type=comic&page=" + page);
        List<Source.WorkSummary> out = new ArrayList<>();
        for (JSONObject m : objects(root.get("data"))) {
            if ("erotica".equals(str(m, "content_rating"))) {
                continue;
            }
            String title = str(m, "title", "");
            if (title.isEmpty()) {
                continue;
            }
            String cover = str(m, "default_thumbnail", str(m, "cover_url", null));
            out.add(new Source.WorkSummary(BASE + "/comic/" + str(m, "slug"), title, cover));
        }
        long total = (long) page * size + out.size() + (out.size() == size ? 1 : 0);
        return new Page<>(out, page, size, total);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        String slug = slug(workId);
        JSONObject root = json(BASE + "/api/comics/" + enc(slug));
        JSONObject comic = object(root.get("comic"));
        if (comic.isEmpty()) {
            comic = root;
        }
        return new Source.WorkDetails(workId, sourceId, workId, str(comic, "title", slug),
                str(comic, "default_thumbnail", null));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        String slug = slug(workId);
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (int page = 1; page <= 50; page++) {
            JSONObject root = json(BASE + "/api/comics/" + enc(slug) + "/chapter-list?lang=en&page=" + page);
            for (JSONObject c : objects(root.get("data"))) {
                double n = number(c.get("chap"), Double.NaN);
                if (Double.isNaN(n) || byNum.containsKey(n)) {
                    continue;
                }
                String chap = str(c, "chap", String.valueOf(n));
                String id = str(c, "hid") + "-chapter-" + chap + "-" + str(c, "lang", "en");
                byNum.put(n, new Source.ChapterSummary(BASE + "/comic/" + slug + "/" + id, workId, n,
                        "Chapter " + chap));
            }
            long last = (long) number(object(root.get("pagination")).get("last_page"), 1);
            if (page >= last) {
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
        Element sv = doc.selectFirst("#sv-data");
        String raw = sv == null ? null : (!sv.data().isBlank() ? sv.data() : sv.attr("data"));
        JSONObject data = raw == null ? new JSONObject() : parseObject(raw);
        List<Source.PageRef> out = new ArrayList<>();
        for (JSONObject img : objects(object(data.get("chapter")).get("images"))) {
            String url = str(img, "url");
            if (url != null && !url.isBlank()) {
                out.add(new Source.PageRef(out.size(), url));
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
            throw new app.common.exceptions.NotFoundException("No page " + index + " in " + chapterId);
        }
        return bytes(refs.get(index).url(), BASE + "/");
    }

    private static String slug(String workId) {
        Matcher m = SLUG.matcher(workId);
        return m.find() ? m.group(1) : workId.substring(workId.lastIndexOf('/') + 1);
    }
}
