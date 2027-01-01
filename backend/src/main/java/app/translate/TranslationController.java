package app.translate;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Arabic overlay boxes for one reader page (cached per source/chapter/page). */
@RestController
public class TranslationController {

    private final TranslationService translations;

    public TranslationController(TranslationService translations) {
        this.translations = translations;
    }

    @GetMapping("/sources/{sourceId}/chapters/{chapterId}/pages/{index}/translation")
    public TranslationService.Response translation(@PathVariable String sourceId,
                                                   @PathVariable String chapterId,
                                                   @PathVariable int index) {
        return translations.translate(sourceId, chapterId, index);
    }
}
