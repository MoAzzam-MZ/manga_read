package app.source;

import app.common.exceptions.NotFoundException;
import net.minidev.json.JSONObject;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MangaBuddy (comizy.io) — a Next.js app: search and work data come from
 * {@code __NEXT_DATA__}, the full chapter list from api.comizy.io, the
 * pictures from the chapter page's data (the site must be the Referer).
 */
@Component
public class MangaBuddyAdapter extends WebAdapter {

    private static final String BASE = "https://comizy.io";
    private static final String API = "https://api.comizy.io";
    private static final Pattern CHAPTER = Pattern.compile("(?i)chapter\\s*([\\d.]+)");
    private static final Pattern SLUG = Pattern.compile("(?i)^chapter-(\\d+(?:-\\d+)?)");

    public MangaBuddyAdapter(IndexHttp http) {
        super(http);
    }

    @Override
    public String type() {
        return "mangabuddy";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        Document doc = page(BASE + "/search?q=" + enc(q));
        List<Source.WorkSummary> out = new ArrayList<>();
        for (JSONObject item : objects(nextData(doc).get("ssrItems"))) {
            if (Boolean.TRUE.equals(item.get("isAdult")) || Boolean.TRUE.equals(item.get("isUncensored"))) {
                continue;
            }
            String title = str(item, "name", "");
            if (title.isEmpty()) {
                continue;
            }
            out.add(new Source.WorkSummary(BASE + str(item, "url", ""), title, str(item, "cover", null)));
        }
        return slice(out, page, size);
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        JSONObject manga = object(nextData(page(workId)).get("initialManga"));
        String title = str(manga, "name", "");
        if (title.isEmpty()) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        return new Source.WorkDetails(workId, sourceId, workId, title, str(manga, "cover", null));
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        JSONObject manga = object(nextData(page(workId)).get("initialManga"));
        List<JSONObject> list = new ArrayList<>();
        String mangaId = str(manga, "id");
        if (mangaId != null) {
            try {
                JSONObject root = json(API + "/titles/" + enc(mangaId) + "/chapters");
                list = objects(object(root.get("data")).get("chapters"));
            } catch (RuntimeException ignored) {
                // the page itself carries the newest 50 chapters
            }
        }
        if (list.isEmpty()) {
            list = objects(manga.get("chapters"));
        }
        Map<Double, Source.ChapterSummary> byNum = new LinkedHashMap<>();
        for (JSONObject c : list) {
            String name = str(c, "name", "");
            String slug = str(c, "slug", "");
            Double n = numberOf(CHAPTER, name);
            if (n == null) {
                n = numberOf(SLUG, slug);
            }
            if (n == null || byNum.containsKey(n)) {
                continue;
            }
            String url = str(c, "url", str(manga, "url", "") + "/" + slug);
            byNum.put(n, new Source.ChapterSummary(BASE + url, workId, n, name.isEmpty() ? "Chapter " + n : name));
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
        JSONObject chapter = object(nextData(page(chapterId)).get("initialChapter"));
        List<Source.PageRef> out = new ArrayList<>();
        Object images = chapter.get("images");
        if (images instanceof net.minidev.json.JSONArray) {
            for (Object url : (net.minidev.json.JSONArray) images) {
                if (url != null && !url.toString().isBlank()) {
                    out.add(new Source.PageRef(out.size(), url.toString()));
                }
            }
        }
        if (out.isEmpty()) {
            for (JSONObject p : objects(chapter.get("pages"))) {
                String url = str(p, "url");
                if (url != null && !url.isBlank()) {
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

    private static Double numberOf(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text == null ? "" : text);
        if (!m.find()) {
            return null;
        }
        try {
            return Double.parseDouble(m.group(1).replace('-', '.'));
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
