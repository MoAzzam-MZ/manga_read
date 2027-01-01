package app.library;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HistoryRepository extends JpaRepository<HistoryEntity, Long> {

    Optional<HistoryEntity> findByChapterId(Long chapterId);

    Page<HistoryEntity> findAllByOrderByReadAtDesc(Pageable pageable);
}
