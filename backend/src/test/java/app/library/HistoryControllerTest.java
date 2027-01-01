package app.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import app.source.ChapterRepository;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HistoryController.class)
@AutoConfigureMockMvc(addFilters = false)
class HistoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private HistoryRepository history;

    @MockitoBean
    private WorkRepository works;

    @MockitoBean
    private ChapterRepository chapters;

    @BeforeEach
    void setUp() {
        HistoryEntity h = new HistoryEntity();
        h.setId(1L);
        h.setWorkId(5L);
        h.setChapterId(9L);
        h.setReadAt(Instant.parse("2026-01-01T12:00:00Z"));
        when(history.findAllByOrderByReadAtDesc(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(h), PageRequest.of(0, 20), 1));

        WorkEntity work = new WorkEntity();
        work.setId(5L);
        work.setSourceId("local");
        work.setExternalId("series");
        work.setTitle("Series");
        when(works.findAllById(anyList())).thenReturn(List.of(work));

        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(9L);
        chapter.setWorkId(5L);
        chapter.setNumber(1.0);
        chapter.setTitle("Ch 1");
        when(chapters.findAllById(anyList())).thenReturn(List.of(chapter));
    }

    @Test
    void listsNewestFirstWithWorkAndChapterData() throws Exception {
        mvc.perform(get("/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].sourceId").value("local"))
                .andExpect(jsonPath("$.content[0].workTitle").value("Series"))
                .andExpect(jsonPath("$.content[0].chapterTitle").value("Ch 1"))
                .andExpect(jsonPath("$.content[0].chapterNumber").value(1.0));
    }

    @Test
    void rejectsOversizedPageWith400() throws Exception {
        mvc.perform(get("/history").param("size", "51")).andExpect(status().isBadRequest());
    }

    @Test
    void deletesEntryAndUnknownIs404() throws Exception {
        when(history.existsById(1L)).thenReturn(true);
        mvc.perform(delete("/history/1")).andExpect(status().isNoContent());
        when(history.existsById(99L)).thenReturn(false);
        mvc.perform(delete("/history/99")).andExpect(status().isNotFound());
    }
}
