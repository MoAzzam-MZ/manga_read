package app.progress;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProgressRepository extends JpaRepository<ProgressEntity, Long> {

    Optional<ProgressEntity> findByChapterId(Long chapterId);

    List<ProgressEntity> findByChapterIdIn(Collection<Long> chapterIds);

    /** Completed chapters of a work — the source of truth for chapters_read. */
    @Query("""
            select count(p) from ProgressEntity p
            where p.completed = true
              and p.chapterId in (select c.id from ChapterEntity c where c.workId = :workId)
            """)
    long countCompletedForWork(@Param("workId") Long workId);
}
