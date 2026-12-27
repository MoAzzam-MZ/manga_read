package app.source.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "sources")
public class SourceEntity {

    @Id
    private String id;

    @Column(nullable = false)
    private String name;

    @Column(name = "lang")
    private String lang;

    @Column(name = "base_url")
    private String baseUrl;

    @Column(name = "index_origin")
    private String indexOrigin;

    @Column(name = "source_type")
    private String sourceType;

    @Column(name = "first_seen", nullable = false)
    private java.time.Instant firstSeen;

    @Column(name = "last_seen", nullable = false)
    private java.time.Instant lastSeen;

    @Column(name = "is_active", nullable = false)
    private Boolean active = true;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLang() { return lang; }
    public void setLang(String lang) { this.lang = lang; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getIndexOrigin() { return indexOrigin; }
    public void setIndexOrigin(String indexOrigin) { this.indexOrigin = indexOrigin; }
    public String getType() { return sourceType; }
    public void setType(String sourceType) { this.sourceType = sourceType; }
    public java.time.Instant getFirstSeen() { return firstSeen; }
    public void setFirstSeen(java.time.Instant firstSeen) { this.firstSeen = firstSeen; }
    public java.time.Instant getLastSeen() { return lastSeen; }
    public void setLastSeen(java.time.Instant lastSeen) { this.lastSeen = lastSeen; }
    public Boolean getIsActive() { return active; }
    public void setIsActive(Boolean active) { this.active = active; }
}
