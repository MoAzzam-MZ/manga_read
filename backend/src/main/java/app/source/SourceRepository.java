package app.source;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import app.source.model.SourceEntity;

public interface SourceRepository extends JpaRepository<SourceEntity, String> {

    List<SourceEntity> findByActiveTrue();

    List<SourceEntity> findByLang(String lang);

    List<SourceEntity> findByActive(boolean active);

    List<SourceEntity> findByLangAndActive(String lang, boolean active);
}
