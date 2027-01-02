package app.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Per-user reader settings mapped to the existing {@code settings} table (V1). */
@Entity
@Table(name = "settings")
public class SettingsEntity {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "reading_direction", nullable = false)
    private String readingDirection;

    @Column(name = "fit_mode", nullable = false)
    private String fitMode;

    @Column(name = "theme", nullable = false)
    private String theme;

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getReadingDirection() {
        return readingDirection;
    }

    public void setReadingDirection(String readingDirection) {
        this.readingDirection = readingDirection;
    }

    public String getFitMode() {
        return fitMode;
    }

    public void setFitMode(String fitMode) {
        this.fitMode = fitMode;
    }

    public String getTheme() {
        return theme;
    }

    public void setTheme(String theme) {
        this.theme = theme;
    }
}
