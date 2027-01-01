package app.library;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Mapped to the pre-existing {@code library_entries} table (V1). */
@Entity
@Table(name = "library_entries")
public class LibraryEntryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "work_id", unique = true)
    private Long workId;

    @Column(name = "anilist_id", unique = true)
    private Long anilistId;

    @Column(name = "category_id")
    private Long categoryId;

    @Column(nullable = false)
    private String status;

    @Column(name = "chapters_read", nullable = false)
    private Integer chaptersRead = 0;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt = Instant.now();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getWorkId() { return workId; }
    public void setWorkId(Long workId) { this.workId = workId; }
    public Long getAnilistId() { return anilistId; }
    public void setAnilistId(Long anilistId) { this.anilistId = anilistId; }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getChaptersRead() { return chaptersRead; }
    public void setChaptersRead(Integer chaptersRead) { this.chaptersRead = chaptersRead; }
    public Instant getAddedAt() { return addedAt; }
    public void setAddedAt(Instant addedAt) { this.addedAt = addedAt; }
}
