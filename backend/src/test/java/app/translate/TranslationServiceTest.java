package app.translate;

import app.source.Source;
import app.source.SourceRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TranslationServiceTest {

    private final PageTranslationRepository repository = mock(PageTranslationRepository.class);
    private final SourceRegistry registry = mock(SourceRegistry.class);
    private final GeminiTranslator gemini = mock(GeminiTranslator.class);
    private final TranslationService service = new TranslationService(repository, registry, gemini);

    @Test
    void cacheHitSkipsTheUpstream() {
        PageTranslationEntity row = new PageTranslationEntity();
        row.setSourceId("s");
        row.setChapterId("c");
        row.setPageIndex(0);
        row.setBoxes("[{\"x\":1,\"y\":2,\"w\":3,\"h\":4,\"text\":\"أهلاً\"}]");
        row.setSourceLang("en");
        when(repository.findBySourceIdAndChapterIdAndPageIndex("s", "c", 0)).thenReturn(Optional.of(row));

        TranslationService.Response response = service.translate("s", "c", 0);
        assertTrue(response.cached());
        assertEquals(1, response.boxes().size());
        assertEquals("أهلاً", response.boxes().get(0).text());
        verify(gemini, never()).translate(any(), anyString());
    }

    @Test
    void firstRequestTranslatesAndStores() {
        Source source = mock(Source.class);
        when(repository.findBySourceIdAndChapterIdAndPageIndex("s", "c", 0)).thenReturn(Optional.empty());
        when(registry.get("s")).thenReturn(source);
        when(source.pageBytes("c", 0)).thenReturn(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0});
        when(gemini.translate(any(), eq("image/png")))
                .thenReturn(new GeminiTranslator.Result("en",
                        List.of(new GeminiTranslator.Box(1, 2, 3, 4, "أهلاً")), false));

        TranslationService.Response response = service.translate("s", "c", 0);
        assertFalse(response.cached());
        assertEquals("en", response.sourceLang());
        verify(repository).save(any(PageTranslationEntity.class));
    }
}
