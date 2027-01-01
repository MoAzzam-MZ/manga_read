package app.source;

import app.common.exceptions.NotFoundException;
import net.minidev.json.JSONObject;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flame Comics (flamecomics.xyz) — a Next.js app: everything comes from
 * {@code __NEXT_DATA__}. {@code /browse} holds the whole catalogue; a chapter
 * is keyed by an opaque token; its images sit on the cdn under the series id.
 */
@Component
public class FlameAdapter extends WebAdapter {

    private static final String BASE = "https://flamecomics.xyz";
    private static final String CDN = "https://cdn.flamecomics.xyz/uploads/images/series";
    private static final Pattern SERIES = Pattern.compile("flamecomics\\.[a-z]+/series/(\\d+)", Pattern.CASE_INSENSITIVE);

    public FlameAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "flame";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        JSONObject props = nextData(page(BASE + "/browse"));
        String needle = norm(q);
        List<Source.WorkSummary> out = new ArrayList<>();
        for (JSONObject s : objects(props.get("series"))) {
            String title = str(s, "title", "");
            if (title.isEmpty()) {
                continue;
            }
            if (!needle.isEmpty() && !norm(title).contains(needle) && !altMatches(s, needle)) {
                continue;
            }
            String id = str(s, "series_id", "");
            out.add(new Source.WorkSummary(BASE + "/series/" + id, title, cover(id, str(s, "cover"))));
        }
        return slice(out, page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        JSONObject series = object(nextData(page(workId)).get("series"));
        String title = str(series, "title", "");
        if (title.isEmpty()) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        String id = workId.replaceAll(".*/series/", "").replaceAll("[^0-9].*$", "");
        return new Source.WorkDetails(workId, sourceId, workId, title, cover(id, str(series, "cover")));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        JSONObject props = nextData(page(workId));
        String id = workId.replaceAll(".*/series/", "").replaceAll("[^0-9].*$", "");
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (JSONObject c : objects(props.get("chapters"))) {
            double n = number(c.get("chapter"), Double.NaN);
            if (Double.isNaN(n) || byNum.containsKey(n)) {
                continue;
            }
            String title = str(c, "chapter_title", "").trim();
            byNum.put(n, new Source.ChapterSummary(BASE + "/series/" + id + "/" + str(c, "token", ""), workId, n,
                    title.isEmpty() ? "Chapter " + n : title));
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
        JSONObject chapter = object(nextData(page(chapterId)).get("chapter"));
        JSONObject images = object(chapter.get("images"));
        List<String> keys = new ArrayList<>(images.keySet());
        keys.sort(FlameAdapter::compareNumbers);
        String seriesId = str(chapter, "series_id", "");
        String token = str(chapter, "token", "");
        List<Source.PageRef> out = new ArrayList<>();
        for (String key : keys) {
            String name = str(object(images.get(key)), "name");
            if (name == null || name.isBlank()) {
                continue;
            }
            StringBuilder url = new StringBuilder(CDN + "/" + seriesId + "/" + token + "/");
            String[] parts = name.split("/");
            for (int i = 0; i < parts.length; i++) {
                url.append(i == 0 ? "" : "/").append(URLEncoder.encode(parts[i], StandardCharsets.UTF_8));
            }
            out.add(new Source.PageRef(out.size(), url.toString()));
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

    private static boolean altMatches(JSONObject series, String needle) {
        Object alt = series.get("altTitles");
        if (alt instanceof net.minidev.json.JSONArray list) {
            for (Object t : list) {
                if (t != null && norm(t.toString()).contains(needle)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String cover(String seriesId, String cover) {
        return CDN + "/" + seriesId + "/" + (cover == null || cover.isBlank() ? "thumbnail.webp" : cover);
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9\\u0600-\\u06ff]", "");
    }

    private static int compareNumbers(String a, String b) {
        try {
            return Double.compare(Double.parseDouble(a), Double.parseDouble(b));
        } catch (NumberFormatException ex) {
            return a.compareTo(b);
        }
    }
}
