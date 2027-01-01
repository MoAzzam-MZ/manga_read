package app.library;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LibraryEntryRepository extends JpaRepository<LibraryEntryEntity, Long> {

    Optional<LibraryEntryEntity> findByWorkId(Long workId);

    Optional<LibraryEntryEntity> findByAnilistId(Long anilistId);

    List<LibraryEntryEntity> findByCategoryId(Long categoryId);

    List<LibraryEntryEntity> findByCategoryIdIsNull();

    /** Atomic bump for a freshly completed chapter; no read-modify-write. */
    @Modifying
    @Query("update LibraryEntryEntity e set e.chaptersRead = coalesce(e.chaptersRead, 0) + 1 where e.workId = :workId")
    int incrementChaptersRead(@Param("workId") Long workId);
}
