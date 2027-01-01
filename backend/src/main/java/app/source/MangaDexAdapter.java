package app.source;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.UpstreamFailedException;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * MangaDex's open API (no auth) — the same upstream behind madoxmanga.com:
 * hashes are manga UUIDs and chapters come from the Arabic feed.
 * Docs: https://api.mangadex.org/docs/
 */
@Component
public class MangaDexAdapter implements SourceAdapter {

    private static final String API = "https://api.mangadex.org";
    private static final String COVERS = "https://uploads.mangadex.org/covers";
    private static final String LANG = "ar";
    private static final int FEED_LIMIT = 500;
    private static final int MAX_FEED_PAGES = 20;

    private final IndexHttp http;

    public MangaDexAdapter(IndexHttp http) {
        this.http = http;
    }

    @Override
    public String type() {
        return "mangadex";
    }

    @Override
    public Page<Source.WorkSummary> search(String sourceId, String q, int page, int size) {
        int limit = Math.max(1, Math.min(size, 100));
        StringBuilder url = new StringBuilder(API + "/manga?limit=" + limit + "&offset=" + (long) page * limit
                + "&includes[]=cover_art&availableTranslatedLanguage[]=" + LANG);
        if (q != null && !q.isBlank()) {
            url.append("&title=").append(URLEncoder.encode(q, StandardCharsets.UTF_8));
        }
        JSONObject root = json(url.toString());
        List<Source.WorkSummary> out = new ArrayList<>();
        for (JSONObject manga : objects(root.get("data"))) {
            out.add(summary(manga));
        }
        return new Page<>(out, page, limit, number(root.get("total")));
    }

    @Override
    public Source.WorkDetails details(String sourceId, String workId) {
        JSONObject root = json(API + "/manga/" + enc(workId) + "?includes[]=cover_art");
        JSONObject manga = (JSONObject) root.get("data");
        if (manga == null) {
            throw new NotFoundException("Unknown work: " + workId);
        }
        Source.WorkSummary s = summary(manga);
        return new Source.WorkDetails(s.id(), sourceId, s.id(), s.title(), s.coverUrl());
    }

    @Override
    public List<Source.ChapterSummary> chapters(String sourceId, String workId) {
        List<Source.ChapterSummary> out = new ArrayList<>();
        long offset = 0;
        // shortcut: reads at most MAX_FEED_PAGES * FEED_LIMIT chapters, raise both if a work tops 10k
        for (int guard = 0; guard < MAX_FEED_PAGES; guard++) {
            JSONObject root = json(API + "/manga/" + enc(workId) + "/feed?translatedLanguage[]=" + LANG
                    + "&order[chapter]=asc&limit=" + FEED_LIMIT + "&offset=" + offset
                    + "&includeExternalUrl=0");
            List<JSONObject> data = objects(root.get("data"));
            if (data.isEmpty()) {
                break;
            }
            for (JSONObject c : data) {
                JSONObject attr = (JSONObject) c.get("attributes");
                double num;
                try {
                    num = Double.parseDouble(str(attr, "chapter"));
                } catch (RuntimeException ex) {
                    continue; // chapter numbers like "12.5" parse; "Oneshot"/null do not
                }
                String title = str(attr, "title");
                out.add(new Source.ChapterSummary(str(c, "id"), workId, num,
                        title == null || title.isBlank() ? "Chapter " + num : title));
            }
            offset += data.size();
            if (offset >= number(root.get("total"))) {
                break;
            }
        }
        return out;
    }

    @Override
    public List<Source.PageRef> pages(String sourceId, String chapterId) {
        JSONObject root = json(API + "/at-home/server/" + enc(chapterId));
        String base = str(root, "baseUrl");
        JSONObject chapter = (JSONObject) root.get("chapter");
        String hash = chapter == null ? null : str(chapter, "hash");
        if (base == null || hash == null) {
            throw new UpstreamFailedException("MangaDex at-home response has no page list");
        }
        List<Source.PageRef> out = new ArrayList<>();
        int i = 0;
        for (Object file : (JSONArray) chapter.get("data")) {
            out.add(new Source.PageRef(i++, base + "/data/" + hash + "/" + file));
        }
        return out;
    }

    @Override
    public byte[] pageBytes(String sourceId, String chapterId, int index) {
        List<Source.PageRef> refs = pages(sourceId, chapterId);
        if (index < 0 || index >= refs.size()) {
            throw new NotFoundException("No page " + index + " in chapter " + chapterId);
        }
        try {
            return http.get(refs.get(index).url());
        } catch (Exception ex) {
            throw new UpstreamFailedException("MangaDex page fetch failed: " + ex.getMessage());
        }
    }

    private Source.WorkSummary summary(JSONObject manga) {
        String id = str(manga, "id");
        JSONObject attr = (JSONObject) manga.get("attributes");
        return new Source.WorkSummary(id, title(attr), cover(id, manga));
    }

    private static String title(JSONObject attr) {
        JSONObject t = attr == null ? null : (JSONObject) attr.get("title");
        if (t == null) {
            return "";
        }
        for (String key : List.of(LANG, "en")) {
            String v = str(t, key);
            if (v != null) {
                return v;
            }
        }
        for (Object v : t.values()) {
            if (v != null) {
                return v.toString();
            }
        }
        return "";
    }

    private static String cover(String id, JSONObject manga) {
        Object rels = manga.get("relationships");
        if (!(rels instanceof JSONArray)) {
            return null;
        }
        for (JSONObject r : objects(rels)) {
            if ("cover_art".equals(str(r, "type"))) {
                JSONObject a = (JSONObject) r.get("attributes");
                String file = a == null ? null : str(a, "fileName");
                if (file != null) {
                    return COVERS + "/" + id + "/" + file + ".512.jpg";
                }
            }
        }
        return null;
    }

    private JSONObject json(String url) {
        try {
            Object root = new JSONParser().parse(http.get(url));
            if (!(root instanceof JSONObject obj)) {
                throw new UpstreamFailedException("MangaDex returned non-object JSON for " + url);
            }
            return obj;
        } catch (UpstreamFailedException ex) {
            throw ex;
        } catch (Exception ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("HTTP 404")) {
                throw new NotFoundException("MangaDex 404 for " + url);
            }
            throw new UpstreamFailedException("MangaDex request failed: " + ex.getMessage());
        }
    }

    private static List<JSONObject> objects(Object array) {
        List<JSONObject> out = new ArrayList<>();
        if (array instanceof JSONArray list) {
            for (Object o : list) {
                if (o instanceof JSONObject obj) {
                    out.add(obj);
                }
            }
        }
        return out;
    }

    private static String str(JSONObject o, String key) {
        Object v = o == null ? null : o.get(key);
        return v == null ? null : v.toString();
    }

    private static long number(Object v) {
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
