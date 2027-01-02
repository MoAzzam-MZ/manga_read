package app.metadata;

import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;

/**
 * Allowlist-only HTML cleaning for every AniList description: tags outside the
 * list (script, iframe, …) and every attribute not named here (on* handlers,
 * javascript: hrefs) are dropped.
 */
public final class DescriptionSanitizer {

    private static final Safelist ALLOWED = Safelist.none()
            .addTags("p", "br", "b", "strong", "i", "em", "u", "a", "ul", "ol", "li", "blockquote")
            .addAttributes("a", "href")
            .addProtocols("a", "href", "http", "https");

    private DescriptionSanitizer() {}

    public static String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return html;
        }
        return Jsoup.clean(html, ALLOWED);
    }
}
