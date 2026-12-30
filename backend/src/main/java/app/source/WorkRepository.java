package app.source;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import app.source.model.WorkEntity;

public interface WorkRepository extends JpaRepository<WorkEntity, Long> {

    Optional<WorkEntity> findBySourceIdAndExternalId(String sourceId, String externalId);

    Page<WorkEntity> findBySourceId(String sourceId, Pageable pageable);

    Page<WorkEntity> findBySourceIdAndTitleContainingIgnoreCase(String sourceId, String title, Pageable pageable);

    boolean existsBySourceIdAndExternalId(String sourceId, String externalId);
}
