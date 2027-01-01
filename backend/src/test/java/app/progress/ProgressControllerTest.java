package app.progress;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import app.library.LibraryService;
import app.source.ChapterRepository;
import app.source.Source;
import app.source.SourceRegistry;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProgressController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProgressControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProgressRepository progress;

    @MockitoBean
    private ChapterRepository chapters;

    @MockitoBean
    private WorkRepository works;

    @MockitoBean
    private SourceRegistry registry;

    @MockitoBean
    private LibraryService library;

    private Source source;

    @BeforeEach
    void setUp() {
        source = mock(Source.class);
        when(registry.get("local")).thenReturn(source);
        WorkEntity work = new WorkEntity();
        work.setId(5L);
        work.setSourceId("local");
        work.setExternalId("series");
        work.setTitle("Series");
        when(works.findById(5L)).thenReturn(Optional.of(work));
        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(9L);
        chapter.setWorkId(5L);
        chapter.setNumber(1.0);
        when(chapters.findById(9L)).thenReturn(Optional.of(chapter));
        when(chapters.findByWorkIdOrderByNumberAsc(5L)).thenReturn(List.of(chapter));
        when(source.pages("9")).thenReturn(List.of(
                new Source.PageRef(0, "/chapters/9/pages/0"),
                new Source.PageRef(1, "/chapters/9/pages/1"),
                new Source.PageRef(2, "/chapters/9/pages/2")));
    }

    @Test
    void returnsPerChapterMapWithDefaults() throws Exception {
        when(progress.findByChapterIdIn(List.of(9L))).thenReturn(List.of());

        mvc.perform(get("/progress/local/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.9.pageIndex").value(0))
                .andExpect(jsonPath("$.9.completed").value(false));
    }

    @Test
    void putUpsertsAndReturnsSavedProgress() throws Exception {
        when(progress.findByChapterId(9L)).thenReturn(Optional.empty());
        when(progress.save(any(ProgressEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(put("/progress/local/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageIndex\":2,\"completed\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pageIndex").value(2))
                .andExpect(jsonPath("$.completed").value(false));
    }

    @Test
    void putRejectsOutOfBoundsPageIndexWith400() throws Exception {
        mvc.perform(put("/progress/local/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageIndex\":3,\"completed\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/progress/local/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageIndex\":-1,\"completed\":false}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void singleChapterProgressReturnsWorkId() throws Exception {
        when(progress.findByChapterId(9L)).thenReturn(Optional.empty());

        mvc.perform(get("/progress/chapter/9").param("sourceId", "local"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workId").value(5))
                .andExpect(jsonPath("$.pageIndex").value(0));
    }

    @Test
    void completingAChapterRecordsHistoryAndBumpsTrackingOnce() throws Exception {
        when(progress.findByChapterId(9L)).thenReturn(Optional.empty());
        when(progress.save(any(ProgressEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(put("/progress/local/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageIndex\":2,\"completed\":true}"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(library)
                .onChapterCompleted(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(true));

        // already completed -> read_at still bumps, but the chapter is not counted again
        ProgressEntity done = new ProgressEntity();
        done.setChapterId(9L);
        done.setCompleted(true);
        when(progress.findByChapterId(9L)).thenReturn(Optional.of(done));
        org.mockito.Mockito.clearInvocations(library);
        mvc.perform(put("/progress/local/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pageIndex\":2,\"completed\":true}"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(library)
                .onChapterCompleted(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(false));
    }
}
