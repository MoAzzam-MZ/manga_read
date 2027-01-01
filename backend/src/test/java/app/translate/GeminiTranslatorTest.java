package app.translate;

import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiTranslatorTest {

    private static String reply(String textJson) {
        return "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":"
                + "\"" + textJson.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
                + "}]}}]}";
    }

    private static String okReply() {
        return reply("""
                {"sourceLang":"en","boxes":[
                  {"x":120,"y":80,"w":300,"h":120,"text":"أهلاً"},
                  {"x":10,"y":20,"w":30,"h":40,"text":""},
                  {"x":5,"y":6,"w":0,"h":10,"text":"skipped"}
                ]}
                """);
    }

    @Test
    void boxesAreParsedAndMalformedEntriesSkipped() {
        var translator = new GeminiTranslator((url, headers, body) -> new TranslationHttp.Response(200, okReply()),
                "key", "gemini-2.5-flash");
        GeminiTranslator.Result result = translator.translate(new byte[] {1, 2, 3}, "image/jpeg");
        assertEquals("en", result.sourceLang());
        assertFalse(result.skipped());
        assertEquals(1, result.boxes().size());
        assertEquals("أهلاً", result.boxes().get(0).text());
        assertEquals(120, result.boxes().get(0).x());
    }

    @Test
    void fencedJsonIsTolerated() {
        String fenced = reply("```json\n{\"sourceLang\":\"ja\",\"boxes\":[{\"x\":1,\"y\":2,\"w\":3,\"h\":4,\"text\":\"مرحبا\"}]}\n```");
        GeminiTranslator.Result result = GeminiTranslator.parse(fenced);
        assertEquals("ja", result.sourceLang());
        assertEquals(1, result.boxes().size());
    }

    @Test
    void arabicPagesAreSkipped() {
        GeminiTranslator.Result result = GeminiTranslator.parse(
                reply("{\"sourceLang\":\"ar\",\"boxes\":[{\"x\":1,\"y\":2,\"w\":3,\"h\":4,\"text\":\"نص\"}]}"));
        assertTrue(result.skipped());
        assertTrue(result.boxes().isEmpty());
    }

    @Test
    void missingKeyFailsWithoutCallingTheUpstream() {
        List<String> calls = new ArrayList<>();
        var translator = new GeminiTranslator((url, headers, body) -> {
            calls.add(url);
            return new TranslationHttp.Response(200, okReply());
        }, "", "gemini-2.5-flash");
        assertThrows(UpstreamFailedException.class, () -> translator.translate(new byte[] {1}, "image/jpeg"));
        assertTrue(calls.isEmpty());
    }

    @Test
    void rateLimitBecomesRateLimitedException() {
        var translator = new GeminiTranslator(
                (url, headers, body) -> new TranslationHttp.Response(429, "{}"), "key", "gemini-2.5-flash");
        assertThrows(RateLimitedException.class, () -> translator.translate(new byte[] {1}, "image/jpeg"));
    }

    @Test
    void keysAreRotatedOn429() {
        AtomicInteger calls = new AtomicInteger();
        var translator = new GeminiTranslator((url, headers, body) -> {
            int n = calls.incrementAndGet();
            return new TranslationHttp.Response(n == 1 ? 429 : 200, n == 1 ? "{}" : okReply());
        }, "first,second", "gemini-2.5-flash");
        GeminiTranslator.Result result = translator.translate(new byte[] {1}, "image/jpeg");
        assertEquals(2, calls.get());
        assertEquals(1, result.boxes().size());
    }

    @Test
    void upstreamErrorBecomesUpstreamFailed() {
        var translator = new GeminiTranslator(
                (url, headers, body) -> new TranslationHttp.Response(403, "{}"), "key", "gemini-2.5-flash");
        assertThrows(UpstreamFailedException.class, () -> translator.translate(new byte[] {1}, "image/jpeg"));
    }

    @Test
    void nonJsonReplyBecomesUpstreamFailed() {
        assertThrows(UpstreamFailedException.class, () -> GeminiTranslator.parse(reply("not json at all")));
    }
}
