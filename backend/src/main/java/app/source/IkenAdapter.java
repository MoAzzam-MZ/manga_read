package app.source;

import app.common.exceptions.NotFoundException;
import net.minidev.json.JSONObject;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Iken theme sites (Azora, azorafly.com): search and chapters come from the
 * JSON API on the {@code api.} subdomain; the chapter's pictures are on its
 * own page (its API now redirects a signed-out caller there).
 */
@Component
public class IkenAdapter extends WebAdapter {

    private static final Map<String, String> SITES = Map.of("madox-azora", "https://azorafly.com");
    private static final Pattern SLUG = Pattern.compile("/series/([^/?#]+)");

    public IkenAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "iken";
    }

    private static String base(String sourceId) {
        String base = SITES.get(sourceId);
        if (base == null) {
            throw new NotFoundException("Unknown Iken source: " + sourceId);
        }
        return base;
    }

    private static String api(String base) {
        return base.replace("https://", "https://api.");
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        String base = base(sourceId);
        JSONObject root = json(api(base) + "/api/query?perPage=18&searchTerm=" + enc(q) + "&page=" + page);
        List<Source.WorkSummary> out = new ArrayList<>();
        for (JSONObject post : objects(root.get("posts"))) {
            String title = str(post, "postTitle", "");
            if (title.isEmpty()) {
                continue;
            }
            out.add(new Source.WorkSummary(base + "/series/" + str(post, "slug"), title,
                    str(post, "featuredImage", null)));
        }
        long total = (long) page * size + out.size() + (out.size() == size ? 1 : 0);
        return new Page<>(out, page, size, total);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        String base = base(sourceId);
        JSONObject post = object(json(api(base) + "/api/post?postSlug=" + enc(slug(workId))).get("post"));
        if (post.isEmpty()) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        return new Source.WorkDetails(workId, sourceId, workId, str(post, "postTitle", slug(workId)),
                str(post, "featuredImage", null));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        String base = base(sourceId);
        String slug = slug(workId);
        JSONObject root = json(api(base) + "/api/post?postSlug=" + enc(slug));
        JSONObject post = object(root.get("post"));
        List<JSONObject> raw = objects(post.get("chapters"));
        if (number(root.get("totalChapterCount"), raw.size()) > raw.size()) {
            try {
                JSONObject full = object(json(api(base) + "/api/chapters?postId=" + str(post, "id")).get("post"));
                if (!objects(full.get("chapters")).isEmpty()) {
                    raw = objects(full.get("chapters"));
                }
            } catch (RuntimeException ignored) {
                // the summary list is enough when the full one fails
            }
        }
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (JSONObject c : raw) {
            double n = number(c.get("number"), Double.NaN);
            if (Double.isNaN(n) || byNum.containsKey(n)) {
                continue;
            }
            String id = base + "/series/" + slug + "/" + str(c, "slug", "") + "#" + str(c, "id", "");
            byNum.put(n, new Source.ChapterSummary(id, workId, n, "الفصل " + n));
        }
        if (byNum.isEmpty()) {
            throw missing("chapters for " + workId);
        }
        List<Source.ChapterSummary> out = new ArrayList<>(byNum.values());
        out.sort(Comparator.comparingDouble(Source.ChapterSummary::number));
        return out;
    }

    @Override
    public List<Source.PageRef> pages(String sourceId, String chapterId) {
        String base = base(sourceId);
        String pageUrl = chapterId.split("#")[0];
        List<Source.PageRef> out = new ArrayList<>();
        try {
            Document doc = page(pageUrl);
            List<Element> own = new ArrayList<>(doc.select("img[data-reader-page-image]"));
            own.sort(Comparator.comparingInt(i -> (int) number(i.attr("data-reader-index"), 0)));
            for (Element img : own) {
                String url = abs(img.attr("src"), base);
                if (url != null) {
                    out.add(new Source.PageRef(out.size(), url));
                }
            }
        } catch (RuntimeException ignored) {
            // fall back to the chapter API below
        }
        if (!out.isEmpty()) {
            return out;
        }
        String id = chapterId.contains("#") ? chapterId.split("#")[1].replaceAll("[^0-9].*$", "") : "";
        if (id.isEmpty()) {
            throw missing("pages at " + chapterId);
        }
        JSONObject root = json(api(base) + "/api/chapter?chapterId=" + enc(id));
        List<JSONObject> images = new ArrayList<>(objects(object(root.get("chapter")).get("images")));
        images.sort(Comparator.comparingDouble(i -> number(i.get("order"), 0)));
        for (JSONObject img : images) {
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
            throw new NotFoundException("No page " + index + " in " + chapterId);
        }
        return bytes(refs.get(index).url(), base(sourceId) + "/");
    }

    private static String slug(String workId) {
        Matcher m = SLUG.matcher(workId);
        return m.find() ? m.group(1) : workId;
    }
}
