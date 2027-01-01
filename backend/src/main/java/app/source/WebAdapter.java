package app.source;

import app.common.exceptions.NotFoundException;
import app.common.exceptions.UpstreamFailedException;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared plumbing for the site adapters (madoxmanga's sources): HTML/JSON
 * fetches that turn a network, parse or HTTP failure into a per-source
 * exception, never a 500.
 */
abstract class WebAdapter implements SourceAdapter {

    protected final IndexHttp http;

    protected WebAdapter(IndexHttp http) {
        this.http = http;
    }

    protected Document page(String url) {
        return page(url, null);
    }

    protected Document page(String url, String referer) {
        return Jsoup.parse(text(url, referer), url);
    }

    protected String text(String url) {
        return text(url, null);
    }

    protected String text(String url, String referer) {
        try {
            byte[] body = referer == null ? http.get(url) : http.get(url, referer);
            return new String(body, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw fail(url, ex);
        }
    }

    protected JSONObject json(String url) {
        String body = text(url);
        JSONObject object = parseObject(body);
        if (object.isEmpty()) {
            throw new UpstreamFailedException(type() + " returned invalid JSON for " + url);
        }
        return object;
    }

    /** Parses a JSON object, or an empty one when the text is not valid JSON. */
    protected static JSONObject parseObject(String body) {
        try {
            Object root = new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(body);
            if (root instanceof JSONObject object) {
                return object;
            }
        } catch (Exception ignored) {
            // not JSON
        }
        return new JSONObject();
    }

    protected byte[] bytes(String url, String referer) {
        try {
            return referer == null ? http.get(url) : http.get(url, referer);
        } catch (Exception ex) {
            throw fail(url, ex);
        }
    }

    protected RuntimeException fail(String url, Exception ex) {
        String message = String.valueOf(ex.getMessage());
        if (message.contains("HTTP 404")) {
            return new NotFoundException(type() + " 404 for " + url);
        }
        return new UpstreamFailedException(type() + " request failed: " + message);
    }

    protected RuntimeException missing(String what) {
        return new NotFoundException(type() + " has no " + what);
    }

    /** Resolves a relative URL against a page, dropping non-HTTP ones. */
    protected static String abs(String href, String base) {
        if (href == null) {
            return null;
        }
        String h = href.trim().replace("&amp;", "&");
        if (h.isEmpty() || h.startsWith("data:")) {
            return null;
        }
        if (h.startsWith("//")) {
            h = "https:" + h;
        }
        try {
            URI uri = URI.create(base).resolve(h.replace(" ", "%20"));
            return "http".equals(uri.getScheme()) || "https".equals(uri.getScheme()) ? uri.toString() : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    protected static String clean(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").trim();
    }

    /** The JSON objects of an array value (anything else is skipped). */
    protected static List<JSONObject> objects(Object array) {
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

    protected static JSONObject object(Object value) {
        return value instanceof JSONObject obj ? obj : new JSONObject();
    }

    protected static String str(JSONObject o, String key) {
        Object v = o == null ? null : o.get(key);
        return v == null ? null : v.toString();
    }

    protected static String str(JSONObject o, String key, String fallback) {
        String s = str(o, key);
        return s == null || s.isBlank() ? fallback : s;
    }

    protected static double number(Object v, double fallback) {
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    protected static String stripTags(String html) {
        return html == null ? "" : clean(html.replaceAll("<[^>]+>", " "));
    }

    /** The Next.js {@code props.pageProps} object of a page (empty when absent). */
    protected static JSONObject nextData(Document doc) {
        org.jsoup.nodes.Element script = doc.selectFirst("script#__NEXT_DATA__");
        if (script == null) {
            return new JSONObject();
        }
        JSONObject root = parseObject(script.data());
        return object(object(root.get("props")).get("pageProps"));
    }

    /** Sites that return one result page at a time: slice the full list locally. */
    protected static <T> Page<T> slice(List<T> all, int page, int size) {
        int s = Math.max(1, size);
        int p = Math.max(0, page);
        int from = Math.min(p * s, all.size());
        int to = Math.min(from + s, all.size());
        return new Page<>(all.subList(from, to), p, s, all.size());
    }

    protected static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
