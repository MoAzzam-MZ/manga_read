package app.source.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "sync_runs")
public class SyncRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "started_at", nullable = false)
    private java.time.Instant startedAt;

    @Column(name = "finished_at")
    private java.time.Instant finishedAt;

    @Column(name = "sources_added", nullable = false)
    private Integer sourcesAdded = 0;

    @Column(name = "sources_removed", nullable = false)
    private Integer sourcesRemoved = 0;

    @Column(name = "error")
    private String error;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public java.time.Instant getStartedAt() { return startedAt; }
    public void setStartedAt(java.time.Instant startedAt) { this.startedAt = startedAt; }
    public java.time.Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(java.time.Instant finishedAt) { this.finishedAt = finishedAt; }
    public Integer getSourcesAdded() { return sourcesAdded; }
    public void setSourcesAdded(Integer sourcesAdded) { this.sourcesAdded = sourcesAdded; }
    public Integer getSourcesRemoved() { return sourcesRemoved; }
    public void setSourcesRemoved(Integer sourcesRemoved) { this.sourcesRemoved = sourcesRemoved; }
    public String getError() { return error; }
    public void setError(String error) { this.error = error; }
}
