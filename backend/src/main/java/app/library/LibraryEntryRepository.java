package app.library;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LibraryEntryRepository extends JpaRepository<LibraryEntryEntity, Long> {

    Optional<LibraryEntryEntity> findByWorkId(Long workId);

    Optional<LibraryEntryEntity> findByAnilistId(Long anilistId);

    List<LibraryEntryEntity> findByCategoryId(Long categoryId);

    List<LibraryEntryEntity> findByCategoryIdIsNull();
}
