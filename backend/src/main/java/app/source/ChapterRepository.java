package app.source;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import app.source.model.ChapterEntity;

public interface ChapterRepository extends JpaRepository<ChapterEntity, Long> {

    Optional<ChapterEntity> findByWorkIdAndExternalId(Long workId, String externalId);

    List<ChapterEntity> findByWorkIdOrderByNumberAsc(Long workId);
}
