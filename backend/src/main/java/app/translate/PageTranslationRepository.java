package app.translate;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PageTranslationRepository extends JpaRepository<PageTranslationEntity, Long> {

    Optional<PageTranslationEntity> findBySourceIdAndChapterIdAndPageIndex(
            String sourceId, String chapterId, Integer pageIndex);
}
