package app.source;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration for sources. All values have safe defaults so the app runs with
 * zero configuration; LIBRARY_DIR is the only one that must point at a real
 * directory for LocalSource to work.
 */
@Component
@ConfigurationProperties(prefix = "manga.source")
public class SourceProperties {

    private Path libraryDir = Path.of(System.getProperty("user.home"), "manga-library");
    private Path cacheDir = Path.of("index-cache");
    private int syncIntervalMinutes = 60;
    private int maxZipEntries = 2000;
    private long maxUnpackedMb = 1024;
    private long maxPdfMb = 256;
    private int maxPdfRenderSide = 8000;
    private long maxResponseMb = 10;
    private Duration sourceTimeout = Duration.ofSeconds(30);
    private String solverUrl; // FlareSolverr endpoint, empty = Cloudflare sources fail cleanly

    public Path getLibraryDir() {
        return libraryDir;
    }

    public void setLibraryDir(Path libraryDir) {
        this.libraryDir = libraryDir;
    }

    public Path getCacheDir() {
        return cacheDir;
    }

    public void setCacheDir(Path cacheDir) {
        this.cacheDir = cacheDir;
    }

    public int getSyncIntervalMinutes() {
        return syncIntervalMinutes;
    }

    public void setSyncIntervalMinutes(int syncIntervalMinutes) {
        this.syncIntervalMinutes = syncIntervalMinutes;
    }

    public int getMaxZipEntries() {
        return maxZipEntries;
    }

    public void setMaxZipEntries(int maxZipEntries) {
        this.maxZipEntries = maxZipEntries;
    }

    public long getMaxUnpackedMb() {
        return maxUnpackedMb;
    }

    public void setMaxUnpackedMb(long maxUnpackedMb) {
        this.maxUnpackedMb = maxUnpackedMb;
    }

    public long getMaxPdfMb() {
        return maxPdfMb;
    }

    public void setMaxPdfMb(long maxPdfMb) {
        this.maxPdfMb = maxPdfMb;
    }

    public int getMaxPdfRenderSide() {
        return maxPdfRenderSide;
    }

    public void setMaxPdfRenderSide(int maxPdfRenderSide) {
        this.maxPdfRenderSide = maxPdfRenderSide;
    }

    public long getMaxResponseMb() {
        return maxResponseMb;
    }

    public void setMaxResponseMb(long maxResponseMb) {
        this.maxResponseMb = maxResponseMb;
    }

    public Duration getSourceTimeout() {
        return sourceTimeout;
    }

    public void setSourceTimeout(Duration sourceTimeout) {
        this.sourceTimeout = sourceTimeout;
    }

    public String getSolverUrl() {
        return solverUrl;
    }

    public void setSolverUrl(String solverUrl) {
        this.solverUrl = solverUrl;
    }
}
