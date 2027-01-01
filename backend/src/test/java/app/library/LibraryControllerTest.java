package app.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import app.progress.ProgressRepository;
import app.source.WorkRepository;
import app.source.model.WorkEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LibraryController.class)
@AutoConfigureMockMvc(addFilters = false)
class LibraryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LibraryEntryRepository entries;

    @MockitoBean
    private CategoryRepository categories;

    @MockitoBean
    private WorkRepository works;

    @MockitoBean
    private LibraryService service;

    @MockitoBean
    private ProgressRepository progress;

    private WorkEntity work;

    @BeforeEach
    void setUp() {
        work = new WorkEntity();
        work.setId(5L);
        work.setSourceId("local");
        work.setExternalId("series");
        work.setTitle("Series");
        when(works.findById(5L)).thenReturn(Optional.of(work));
        when(works.findAllById(anyList())).thenReturn(List.of(work));
        when(categories.findAll()).thenReturn(List.of());
        when(entries.save(any(LibraryEntryEntity.class))).thenAnswer(inv -> {
            LibraryEntryEntity e = inv.getArgument(0);
            if (e.getId() == null) {
                e.setId(1L);
            }
            return e;
        });
    }

    private static LibraryEntryEntity entry(long id, Long workId, String status, Long categoryId, Instant addedAt) {
        LibraryEntryEntity e = new LibraryEntryEntity();
        e.setId(id);
        e.setWorkId(workId);
        e.setStatus(status);
        e.setCategoryId(categoryId);
        e.setAddedAt(addedAt);
        return e;
    }

    @Test
    void addsBySourceAndWorkId() throws Exception {
        when(service.resolveWork("local", "5")).thenReturn(work);
        when(entries.findByWorkId(5L)).thenReturn(Optional.empty());

        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"local\",\"workId\":\"5\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.workId").value(5))
                .andExpect(jsonPath("$.sourceId").value("local"))
                .andExpect(jsonPath("$.title").value("Series"))
                .andExpect(jsonPath("$.status").value("reading"));
    }

    @Test
    void addsByAnilistId() throws Exception {
        when(entries.findByAnilistId(77L)).thenReturn(Optional.empty());

        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"anilistId\":77}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.anilistId").value(77))
                .andExpect(jsonPath("$.workId").doesNotExist());
    }

    @Test
    void duplicateWorkAndDuplicateAnilistAre409() throws Exception {
        when(service.resolveWork("local", "5")).thenReturn(work);
        when(entries.findByWorkId(5L)).thenReturn(Optional.of(entry(1L, 5L, "reading", null, Instant.now())));
        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"local\",\"workId\":\"5\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://manga.reader/problem/duplicate"));

        when(entries.findByAnilistId(77L)).thenReturn(Optional.of(entry(2L, null, "reading", null, Instant.now())));
        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"anilistId\":77}"))
                .andExpect(status().isConflict());
    }

    @Test
    void constraintRaceOnInsertIs409Not500() throws Exception {
        when(service.resolveWork("local", "5")).thenReturn(work);
        when(entries.findByWorkId(5L)).thenReturn(Optional.empty());
        when(entries.save(any(LibraryEntryEntity.class)))
                .thenThrow(new DataIntegrityViolationException("library_entries_work_id_key"));

        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceId\":\"local\",\"workId\":\"5\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsEmptyBodyWith400() throws Exception {
        mvc.perform(post("/library")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listsWithCategoryFilterAndTitleSort() throws Exception {
        LibraryEntryEntity a = entry(1L, 5L, "reading", null, Instant.parse("2026-01-01T00:00:00Z"));
        when(entries.findAll()).thenReturn(List.of(a));
        when(entries.findByCategoryId(null)).thenReturn(List.of());

        mvc.perform(get("/library"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].title").value("Series"));

        mvc.perform(get("/library").param("sort", "title"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Series"));

        // an unknown category name matches nothing rather than erroring
        when(categories.findByNameIgnoreCase("nope")).thenReturn(Optional.empty());
        mvc.perform(get("/library").param("category", "nope"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void rejectsOversizedPageWith400() throws Exception {
        mvc.perform(get("/library").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://manga.reader/problem/bad-request"));
        mvc.perform(get("/library").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://manga.reader/problem/bad-request"));
    }

    @Test
    void patchesStatusAndCategory() throws Exception {
        LibraryEntryEntity existing = entry(1L, 5L, "reading", null, Instant.now());
        when(entries.findById(1L)).thenReturn(Optional.of(existing));
        CategoryEntity category = new CategoryEntity();
        category.setId(3L);
        category.setName("Favs");
        when(categories.findById(3L)).thenReturn(Optional.of(category));

        mvc.perform(patch("/library/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"completed\",\"categoryId\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("completed"))
                .andExpect(jsonPath("$.category.name").value("Favs"));

        // explicit null unlinks the category
        mvc.perform(patch("/library/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").doesNotExist());
        org.assertj.core.api.Assertions.assertThat(existing.getCategoryId()).isNull();
    }

    @Test
    void patchUnknownCategoryIs404() throws Exception {
        when(entries.findById(1L)).thenReturn(Optional.of(entry(1L, 5L, "reading", null, Instant.now())));
        when(categories.findById(9L)).thenReturn(Optional.empty());
        mvc.perform(patch("/library/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":9}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deletesEntryAndUnknownIs404() throws Exception {
        when(entries.existsById(1L)).thenReturn(true);
        mvc.perform(delete("/library/1")).andExpect(status().isNoContent());
        when(entries.existsById(99L)).thenReturn(false);
        mvc.perform(delete("/library/99")).andExpect(status().isNotFound());
    }

    @Test
    void trackingSetsChaptersRead() throws Exception {
        when(entries.findById(1L)).thenReturn(Optional.of(entry(1L, 5L, "reading", null, Instant.now())));

        mvc.perform(put("/library/1/tracking")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chaptersRead\":12}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chaptersRead").value(12));

        mvc.perform(put("/library/1/tracking")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chaptersRead\":-1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void chaptersReadComesFromCompletedProgress() throws Exception {
        // stored 12, but two chapters are completed in progress -> progress wins
        when(entries.findById(1L)).thenReturn(Optional.of(entry(1L, 5L, "reading", null, Instant.now())));
        when(progress.countCompletedForWork(5L)).thenReturn(2L);

        mvc.perform(put("/library/1/tracking")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chaptersRead\":12}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chaptersRead").value(2));

        when(entries.findAll()).thenReturn(List.of(entry(1L, 5L, "reading", null, Instant.now())));
        mvc.perform(get("/library"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].chaptersRead").value(2));
    }
}
