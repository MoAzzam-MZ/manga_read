package app.metadata;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Red-to-green cover for the sanitizer's protocol allowlist, not just attribute stripping. */
class DescriptionSanitizerTest {

    @Test
    void javascriptAndDataHrefsAreStrippedWhileHttpsSurvives() {
        String html = "<p>a<a href=\"javascript:alert(1)\">evil</a>"
                + "<a href=\"data:text/html,<script>x</script>\">evil2</a>"
                + "<a href=\"https://example.com\">good</a></p>";
        String clean = DescriptionSanitizer.sanitize(html);

        assertTrue(clean.contains("https://example.com"), clean);
        assertFalse(clean.toLowerCase().contains("javascript:"), clean);
        assertFalse(clean.toLowerCase().contains("data:"), clean);
        assertFalse(clean.contains("alert"), clean);
    }

    @Test
    void blankAndNullPassThrough() {
        assertEquals(null, DescriptionSanitizer.sanitize(null));
        assertEquals("  ", DescriptionSanitizer.sanitize("  "));
    }
}
