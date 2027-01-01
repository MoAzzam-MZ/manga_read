package app.translate;

import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * One-shot page translation: Gemini Vision reads the page and returns the Arabic
 * text of every bubble in the same call (no second OCR/translate round-trip).
 */
@Component
public class GeminiTranslator {

    public record Box(int x, int y, int w, int h, String text) {}

    public record Result(String sourceLang, List<Box> boxes, boolean skipped) {}

    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/";

    private static final String PROMPT = """
            You translate comic/manga page images into Arabic for an Arabic reader.
            Find every text bubble, caption, narration box or floating text on the page.
            Return sourceLang as the ISO 639-1 code of the page's own text language.
            For each text area return the box in the 0-1000 scale relative to the whole image:
            x = left edge, y = top edge, w = width, h = height, tightly around that bubble's text,
            and text = the natural Modern Standard Arabic translation of the text in that bubble.
            Do not include sound effects that are drawn art, page numbers or watermarks.
            Do not merge separate bubbles and do not add commentary.
            If the page's text is already Arabic, return sourceLang "ar" and an empty boxes array.
            """;

    private final TranslationHttp http;
    private final List<String> keys;
    private final List<String> models;

    public GeminiTranslator(TranslationHttp http,
                            @Value("${translation.gemini-key:}") String geminiKey,
                            @Value("${translation.gemini-model:gemini-2.5-flash}") String geminiModel) {
        this.http = http;
        this.keys = split(geminiKey);
        this.models = split(geminiModel);
    }

    public Result translate(byte[] image, String mimeType) {
        if (keys.isEmpty()) {
            throw new UpstreamFailedException("Translation is not configured: set GEMINI_API_KEY");
        }
        String body = requestBody(image, mimeType);
        boolean rateLimited = false;
        for (String model : models) {
            for (String key : keys) {
                TranslationHttp.Response response;
                try {
                    response = http.post(ENDPOINT + model + ":generateContent",
                            Map.of("x-goog-api-key", key), body);
                } catch (IOException ex) {
                    throw new UpstreamFailedException("Gemini request failed: " + ex.getMessage());
                }
                if (response.status() == 429) {
                    rateLimited = true;
                    continue;
                }
                if (response.status() >= 500) {
                    continue;
                }
                if (response.status() >= 400) {
                    throw new UpstreamFailedException("Gemini returned HTTP " + response.status());
                }
                return parse(response.body());
            }
        }
        if (rateLimited) {
            throw new RateLimitedException("Gemini rate limit reached, try again shortly");
        }
        throw new UpstreamFailedException("Gemini is unavailable");
    }

    private static String requestBody(byte[] image, String mimeType) {
        JSONObject inline = new JSONObject();
        inline.put("mime_type", mimeType);
        inline.put("data", Base64.getEncoder().encodeToString(image));

        JSONObject imagePart = new JSONObject();
        imagePart.put("inline_data", inline);
        JSONObject textPart = new JSONObject();
        textPart.put("text", PROMPT);

        JSONObject content = new JSONObject();
        content.put("parts", List.of(imagePart, textPart));

        JSONObject schema = new JSONObject();
        schema.put("type", "OBJECT");
        schema.put("properties", Map.of(
                "sourceLang", Map.of("type", "STRING"),
                "boxes", Map.of("type", "ARRAY", "items", Map.of(
                        "type", "OBJECT",
                        "properties", Map.of(
                                "x", Map.of("type", "INTEGER"),
                                "y", Map.of("type", "INTEGER"),
                                "w", Map.of("type", "INTEGER"),
                                "h", Map.of("type", "INTEGER"),
                                "text", Map.of("type", "STRING")),
                        "required", List.of("x", "y", "w", "h", "text")))));
        schema.put("required", List.of("sourceLang", "boxes"));

        JSONObject config = new JSONObject();
        config.put("responseMimeType", "application/json");
        config.put("responseSchema", schema);
        config.put("temperature", 0.1);

        JSONObject root = new JSONObject();
        root.put("contents", List.of(content));
        root.put("generationConfig", config);
        return root.toJSONString();
    }

    /** Parses {@code candidates[0].content.parts[].text}, tolerating ``` fences and bad entries. */
    public static Result parse(String body) {
        String text;
        try {
            JSONObject root = (JSONObject) new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(body);
            JSONObject candidate = (JSONObject) first(((JSONArray) root.get("candidates")));
            JSONObject content = (JSONObject) candidate.get("content");
            StringBuilder sb = new StringBuilder();
            JSONArray parts = (JSONArray) content.get("parts");
            for (Object part : parts) {
                Object t = ((JSONObject) part).get("text");
                if (t != null) {
                    sb.append(t);
                }
            }
            text = sb.toString().trim();
        } catch (Exception ex) {
            throw new UpstreamFailedException("Gemini returned an unreadable reply");
        }
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```[a-zA-Z]*\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        JSONObject parsed;
        try {
            parsed = (JSONObject) new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(text);
        } catch (Exception ex) {
            throw new UpstreamFailedException("Gemini did not return JSON");
        }
        String sourceLang = String.valueOf(parsed.getOrDefault("sourceLang", "")).trim().toLowerCase();
        boolean skipped = sourceLang.equals("ar");
        List<Box> boxes = new ArrayList<>();
        if (!skipped && parsed.get("boxes") instanceof JSONArray list) {
            for (Object entry : list) {
                if (!(entry instanceof JSONObject o)) {
                    continue;
                }
                String label = o.get("text") instanceof String s ? s.trim() : "";
                if (label.isEmpty()) {
                    continue;
                }
                int x = clamp(o.get("x"));
                int y = clamp(o.get("y"));
                int w = clamp(o.get("w"));
                int h = clamp(o.get("h"));
                if (w < 1 || h < 1) {
                    continue;
                }
                boxes.add(new Box(x, y, w, h, label));
            }
        }
        return new Result(sourceLang, boxes, skipped);
    }

    private static Object first(JSONArray array) {
        if (array == null || array.isEmpty()) {
            throw new UpstreamFailedException("Gemini returned no candidates");
        }
        return array.get(0);
    }

    private static int clamp(Object value) {
        int n = value instanceof Number number ? number.intValue() : 0;
        return Math.max(0, Math.min(1000, n));
    }

    private static List<String> split(String raw) {
        return Arrays.stream(raw == null ? new String[0] : raw.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
