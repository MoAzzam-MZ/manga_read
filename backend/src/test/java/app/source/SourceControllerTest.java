package app.source;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import app.common.exceptions.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SourceController.class)
@AutoConfigureMockMvc(addFilters = false)
class SourceControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SourceRegistry registry;

    @MockitoBean
    private WorkRepository works;

    @MockitoBean
    private ChapterRepository chapters;

    private Source local;

    @BeforeEach
    void setUp() {
        local = mock(Source.class);
        when(registry.get("local")).thenReturn(local);
    }

    @Test
    void listsLocalSourceWithoutExposingFilePaths() throws Exception {
        when(registry.all()).thenReturn(List.of(
                new SourceRegistry.SourceInfo("local", "Local", "local", true, null, null)));

        mvc.perform(get("/sources"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("local"))
                .andExpect(jsonPath("$[0].name").value("Local"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(".cbz"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("/"))));
    }

    @Test
    void searchesLocalWorks() throws Exception {
        when(local.search("Series", 0, 20)).thenReturn(new Page<>(
                List.of(new Source.WorkSummary("17", "Series", null)), 0, 20, 1));

        mvc.perform(get("/sources/local/search").param("q", "Series"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].title").value("Series"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(".cbz"))));
    }

    @Test
    void exposesWorkChapterAndPageRoutesUnderSource() throws Exception {
        when(local.details("17")).thenReturn(new Source.WorkDetails("17", "local", "series-dir", "Series", null));
        when(local.chapters("17")).thenReturn(List.of(
                new Source.ChapterSummary("2", "17", 2, "Chapter 2"),
                new Source.ChapterSummary("10", "17", 10, "Chapter 10")));
        when(local.pages("2")).thenReturn(List.of(new Source.PageRef(0, "/chapters/2/pages/0")));

        mvc.perform(get("/sources/local/works/17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Series"));
        mvc.perform(get("/sources/local/works/17/chapters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].number").value(2))
                .andExpect(jsonPath("$[1].number").value(10));
        mvc.perform(get("/sources/local/chapters/2/pages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].index").value(0));
    }

    @Test
    void pageBytesHaveImageTypeAndConditionalEtag() throws Exception {
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 1};
        when(local.pageBytes("2", 0)).thenReturn(png);

        var first = mvc.perform(get("/sources/local/chapters/2/pages/0"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png))
                .andExpect(header().exists("ETag"))
                .andReturn();
        String etag = first.getResponse().getHeader("ETag");

        mvc.perform(get("/sources/local/chapters/2/pages/0").header("If-None-Match", etag))
                .andExpect(status().isNotModified());
    }

    @Test
    void missingPageReturnsNotFound() throws Exception {
        when(local.pageBytes("2", 999)).thenThrow(new NotFoundException("Page not found"));

        mvc.perform(get("/sources/local/chapters/2/pages/999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void traversalWorkIdIsRejected() throws Exception {
        mvc.perform(get("/sources/local/works/..%2f..%2fetc"))
                .andExpect(status().isBadRequest());
    }
}
