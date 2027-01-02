package app.settings;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import app.auth.User;
import app.auth.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SettingsController.class)
@AutoConfigureMockMvc(addFilters = false)
class SettingsControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SettingsRepository settings;

    @MockitoBean
    private UserRepository users;

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(7L);
        user.setUsername("reader");
        when(users.findByUsername("reader")).thenReturn(Optional.of(user));
    }

    @Test
    void returnsDefaultsWhenNoRowExists() throws Exception {
        when(settings.findById(7L)).thenReturn(Optional.empty());

        mvc.perform(get("/settings").principal(() -> "reader"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readingDirection").value("LTR"))
                .andExpect(jsonPath("$.fitMode").value("cover"))
                .andExpect(jsonPath("$.theme").value("dark"));
    }

    @Test
    void returnsStoredRow() throws Exception {
        SettingsEntity stored = new SettingsEntity();
        stored.setUserId(7L);
        stored.setReadingDirection("RTL");
        stored.setFitMode("width");
        stored.setTheme("light");
        when(settings.findById(7L)).thenReturn(Optional.of(stored));

        mvc.perform(get("/settings").principal(() -> "reader"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readingDirection").value("RTL"))
                .andExpect(jsonPath("$.fitMode").value("width"))
                .andExpect(jsonPath("$.theme").value("light"));
    }

    @Test
    void putCreatesRowForUserAndReturnsIt() throws Exception {
        when(settings.findById(7L)).thenReturn(Optional.empty());
        when(settings.save(any(SettingsEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        mvc.perform(put("/settings").principal(() -> "reader")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"readingDirection\":\"RTL\",\"fitMode\":\"contain\",\"theme\":\"light\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readingDirection").value("RTL"))
                .andExpect(jsonPath("$.fitMode").value("contain"))
                .andExpect(jsonPath("$.theme").value("light"));
    }

    @Test
    void putRejectsUnknownEnumValueWithoutSaving() throws Exception {
        mvc.perform(put("/settings").principal(() -> "reader")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"readingDirection\":\"TTB\",\"fitMode\":\"cover\",\"theme\":\"dark\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://manga.reader/problem/bad-request"));
        verify(settings, never()).save(any(SettingsEntity.class));
    }

    @Test
    void putRejectsMissingField() throws Exception {
        mvc.perform(put("/settings").principal(() -> "reader")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"readingDirection\":\"RTL\"}"))
                .andExpect(status().isBadRequest());
    }
}
