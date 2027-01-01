package app.library;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CategoryController.class)
@AutoConfigureMockMvc(addFilters = false)
class CategoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryRepository categories;

    @BeforeEach
    void setUp() {
        when(categories.save(any(CategoryEntity.class))).thenAnswer(inv -> {
            CategoryEntity e = inv.getArgument(0);
            if (e.getId() == null) {
                e.setId(4L);
            }
            return e;
        });
    }

    @Test
    void listsCategories() throws Exception {
        CategoryEntity c = new CategoryEntity();
        c.setId(1L);
        c.setName("Favs");
        when(categories.findAll()).thenReturn(List.of(c));

        mvc.perform(get("/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Favs"));
    }

    @Test
    void createsCategoryAndRejectsDuplicates() throws Exception {
        when(categories.findByNameIgnoreCase("Favs")).thenReturn(Optional.empty());
        mvc.perform(post("/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Favs\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(4))
                .andExpect(jsonPath("$.name").value("Favs"));

        CategoryEntity existing = new CategoryEntity();
        existing.setId(1L);
        existing.setName("Favs");
        when(categories.findByNameIgnoreCase("favs")).thenReturn(Optional.of(existing));
        mvc.perform(post("/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"favs\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsBlankNameWith400() throws Exception {
        mvc.perform(post("/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void renamesCategory() throws Exception {
        CategoryEntity entity = new CategoryEntity();
        entity.setId(3L);
        entity.setName("Old");
        when(categories.findById(3L)).thenReturn(Optional.of(entity));
        when(categories.findByNameIgnoreCase("New")).thenReturn(Optional.empty());

        mvc.perform(patch("/categories/3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"New\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New"));
    }

    @Test
    void deletesCategoryAndUnknownIs404() throws Exception {
        when(categories.existsById(3L)).thenReturn(true);
        mvc.perform(delete("/categories/3")).andExpect(status().isNoContent());
        when(categories.existsById(9L)).thenReturn(false);
        mvc.perform(delete("/categories/9")).andExpect(status().isNotFound());
    }
}
