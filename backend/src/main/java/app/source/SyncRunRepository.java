package app.source;

import org.springframework.data.jpa.repository.JpaRepository;

import app.source.model.SyncRunEntity;

public interface SyncRunRepository extends JpaRepository<SyncRunEntity, Long> {}
