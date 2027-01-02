package app.search;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.ProblemDetail;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UnifiedSearchController.class)
@AutoConfigureMockMvc(addFilters = false)
class UnifiedSearchControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UnifiedSearchService service;

    @Test
    void returnsGroupedResultsAndPerSourceErrorsWith200() throws Exception {
        ProblemDetail timeout = ProblemDetail.forStatusAndDetail(
                org.springframework.http.HttpStatusCode.valueOf(504), "Source timed out after 5000 ms");
        timeout.setTitle("Upstream Timeout");
        timeout.setType(URI.create("https://manga.reader/problem/upstream-timeout"));
        when(service.search("nana", 0, 20)).thenReturn(new UnifiedSearchService.SearchResponse(
                "nana", 0, 20,
                List.of(new UnifiedSearchService.SearchGroup("local", "source", "local",
                        List.of(new UnifiedSearchService.SearchItem("1", "Nana", null, null)), 1)),
                List.of(new UnifiedSearchService.SourceError("archive", timeout))));

        mvc.perform(get("/search").param("q", "nana"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query").value("nana"))
                .andExpect(jsonPath("$.groups[0].sourceId").value("local"))
                .andExpect(jsonPath("$.groups[0].kind").value("source"))
                .andExpect(jsonPath("$.groups[0].items[0].title").value("Nana"))
                .andExpect(jsonPath("$.errors[0].sourceId").value("archive"))
                .andExpect(jsonPath("$.errors[0].error.status").value(504))
                .andExpect(jsonPath("$.errors[0].error.type")
                        .value("https://manga.reader/problem/upstream-timeout"));
    }

    @Test
    void blankQueryIsBadRequest() throws Exception {
        mvc.perform(get("/search").param("q", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://manga.reader/problem/bad-request"));
    }

    @Test
    void sizeAboveFiftyIsBadRequest() throws Exception {
        mvc.perform(get("/search").param("q", "nana").param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void negativePageIsBadRequest() throws Exception {
        mvc.perform(get("/search").param("q", "nana").param("page", "-1"))
                .andExpect(status().isBadRequest());
    }
}
