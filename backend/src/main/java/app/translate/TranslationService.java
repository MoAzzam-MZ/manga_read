package app.translate;

import app.source.SourceRegistry;
import net.minidev.json.JSONArray;
import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Serves a page's Arabic overlay boxes, translating through Gemini once and
 * caching the result in {@code page_translations}.
 */
@Service
public class TranslationService {

    public record Response(List<GeminiTranslator.Box> boxes, String sourceLang, boolean skipped, boolean cached) {}

    private final PageTranslationRepository repository;
    private final SourceRegistry registry;
    private final GeminiTranslator gemini;

    public TranslationService(PageTranslationRepository repository, SourceRegistry registry,
                              GeminiTranslator gemini) {
        this.repository = repository;
        this.registry = registry;
        this.gemini = gemini;
    }

    public Response translate(String sourceId, String chapterId, int index) {
        Optional<PageTranslationEntity> cached = repository.findBySourceIdAndChapterIdAndPageIndex(
                sourceId, chapterId, index);
        if (cached.isPresent()) {
            PageTranslationEntity row = cached.get();
            return new Response(parseBoxes(row.getBoxes()), row.getSourceLang(),
                    Boolean.TRUE.equals(row.getSkipped()), true);
        }
        byte[] image = registry.get(sourceId).pageBytes(chapterId, index);
        GeminiTranslator.Result result = gemini.translate(image, mimeType(image));

        PageTranslationEntity row = new PageTranslationEntity();
        row.setSourceId(sourceId);
        row.setChapterId(chapterId);
        row.setPageIndex(index);
        row.setBoxes(serializeBoxes(result.boxes()));
        row.setSourceLang(result.sourceLang());
        row.setSkipped(result.skipped());
        repository.save(row);
        return new Response(result.boxes(), result.sourceLang(), result.skipped(), false);
    }

    private static String serializeBoxes(List<GeminiTranslator.Box> boxes) {
        JSONArray array = new JSONArray();
        for (GeminiTranslator.Box box : boxes) {
            JSONObject o = new JSONObject();
            o.put("x", box.x());
            o.put("y", box.y());
            o.put("w", box.w());
            o.put("h", box.h());
            o.put("text", box.text());
            array.add(o);
        }
        return array.toJSONString();
    }

    private static List<GeminiTranslator.Box> parseBoxes(String json) {
        List<GeminiTranslator.Box> out = new ArrayList<>();
        try {
            Object parsed = new JSONParser(JSONParser.MODE_JSON_SIMPLE).parse(json == null ? "[]" : json);
            if (parsed instanceof JSONArray array) {
                for (Object entry : array) {
                    if (entry instanceof JSONObject o && o.get("text") instanceof String text) {
                        out.add(new GeminiTranslator.Box(intOf(o.get("x")), intOf(o.get("y")),
                                intOf(o.get("w")), intOf(o.get("h")), text));
                    }
                }
            }
        } catch (Exception ignored) {
            // a corrupt cached row translates as an empty page rather than a 500
        }
        return out;
    }

    private static int intOf(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static String mimeType(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P'
                && bytes[2] == 'N' && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return "image/jpeg";
    }
}
