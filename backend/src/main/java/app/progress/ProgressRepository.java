package app.progress;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProgressRepository extends JpaRepository<ProgressEntity, Long> {

    Optional<ProgressEntity> findByChapterId(Long chapterId);

    List<ProgressEntity> findByChapterIdIn(Collection<Long> chapterIds);
}
