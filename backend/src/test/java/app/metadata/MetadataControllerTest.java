package app.metadata;

import app.common.exceptions.NotFoundException;
import app.source.Page;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MetadataController.class)
@AutoConfigureMockMvc(addFilters = false)
class MetadataControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MetadataProvider provider;

    @Test
    void searchReturnsIsAdultFlagInJson() throws Exception {
        when(provider.search("teacher", 0)).thenReturn(new Page<>(
                List.of(new MetadataProvider.MediaSummary(88268L, "Kocchi Muite! Sensei", null, true)),
                0, 25, 1));

        mvc.perform(get("/metadata/search").param("q", "teacher"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(88268))
                .andExpect(jsonPath("$.content[0].isAdult").value(true))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void mediaReturnsExternalLinks() throws Exception {
        when(provider.byId(88268L)).thenReturn(new MetadataProvider.MediaDetails(88268L,
                "Kocchi Muite! Sensei", "<p>desc</p>", null, true, List.of("Romance"),
                "RELEASING", 12, "https://anilist.co/manga/88268",
                List.of(new MetadataProvider.ExternalLink("MangaUpdates",
                        "https://www.mangaupdates.com/series.html?id=1", "MANGA"))));

        mvc.perform(get("/metadata/88268"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isAdult").value(true))
                .andExpect(jsonPath("$.externalLinks[0].site").value("MangaUpdates"))
                .andExpect(jsonPath("$.externalLinks[0].url")
                        .value("https://www.mangaupdates.com/series.html?id=1"));
    }

    @Test
    void blankQueryIsBadRequest() throws Exception {
        mvc.perform(get("/metadata/search").param("q", " "))
                .andExpect(status().isBadRequest());
    }

    @Test
    void pageBeyondHarvestCapIsBadRequest() throws Exception {
        mvc.perform(get("/metadata/search").param("q", "teacher").param("page", "21"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownIdIsNotFound() throws Exception {
        when(provider.byId(1L)).thenThrow(new NotFoundException("Unknown AniList media: 1"));

        mvc.perform(get("/metadata/1"))
                .andExpect(status().isNotFound());
    }
}
