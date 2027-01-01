package app.library;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import app.common.exceptions.NotFoundException;
import app.source.Source;
import app.source.SourceRegistry;
import app.source.WorkRepository;
import app.source.model.ChapterEntity;
import app.source.model.WorkEntity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class LibraryServiceTest {

    private final WorkRepository works = mock(WorkRepository.class);
    private final SourceRegistry registry = mock(SourceRegistry.class);
    private final LibraryEntryRepository entries = mock(LibraryEntryRepository.class);
    private final HistoryRepository history = mock(HistoryRepository.class);
    private final LibraryService service = new LibraryService(works, registry, entries, history);

    @Test
    void resolvesAnExistingLocalWorkByDbId() {
        WorkEntity work = new WorkEntity();
        work.setId(5L);
        work.setSourceId("local");
        when(works.findById(5L)).thenReturn(Optional.of(work));

        assertThat(service.resolveWork("local", "5")).isSameAs(work);
    }

    @Test
    void rejectsANumericIdOwnedByAnotherSource() {
        WorkEntity local = new WorkEntity();
        local.setId(5L);
        local.setSourceId("local");
        when(works.findById(5L)).thenReturn(Optional.of(local));

        assertThatThrownBy(() -> service.resolveWork("comick", "5"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void upsertsARemoteWorkFromAdapterDetails() {
        Source source = mock(Source.class);
        when(registry.get("comick")).thenReturn(source);
        when(works.findBySourceIdAndExternalId("comick", "abc")).thenReturn(Optional.empty());
        when(source.details("abc")).thenReturn(
                new Source.WorkDetails("abc", "comick", "abc", "Remote Title", "https://c/1.jpg"));
        when(works.save(any(WorkEntity.class))).thenAnswer(inv -> {
            WorkEntity w = inv.getArgument(0);
            w.setId(42L);
            return w;
        });

        WorkEntity saved = service.resolveWork("comick", "abc");

        assertThat(saved.getId()).isEqualTo(42L);
        assertThat(saved.getSourceId()).isEqualTo("comick");
        assertThat(saved.getExternalId()).isEqualTo("abc");
        assertThat(saved.getTitle()).isEqualTo("Remote Title");
        assertThat(saved.getCoverUrl()).isEqualTo("https://c/1.jpg");
    }

    @Test
    void completionWritesHistoryAndBumpsTrackedWork() {
        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(9L);
        chapter.setWorkId(5L);
        when(history.findByChapterId(9L)).thenReturn(Optional.empty());
        LibraryEntryEntity entry = new LibraryEntryEntity();
        entry.setId(1L);
        entry.setWorkId(5L);
        entry.setChaptersRead(3);
        when(entries.findByWorkId(5L)).thenReturn(Optional.of(entry));

        service.onChapterCompleted(chapter);

        ArgumentCaptor<HistoryEntity> historyCaptor = ArgumentCaptor.forClass(HistoryEntity.class);
        verify(history).save(historyCaptor.capture());
        assertThat(historyCaptor.getValue().getChapterId()).isEqualTo(9L);
        assertThat(historyCaptor.getValue().getWorkId()).isEqualTo(5L);
        assertThat(historyCaptor.getValue().getReadAt()).isNotNull();
        assertThat(entry.getChaptersRead()).isEqualTo(4);
    }

    @Test
    void completionWithoutLibraryEntryStillWritesHistory() {
        ChapterEntity chapter = new ChapterEntity();
        chapter.setId(9L);
        chapter.setWorkId(5L);
        when(history.findByChapterId(9L)).thenReturn(Optional.empty());
        when(entries.findByWorkId(5L)).thenReturn(Optional.empty());

        service.onChapterCompleted(chapter);

        verify(history).save(any(HistoryEntity.class));
    }
}
