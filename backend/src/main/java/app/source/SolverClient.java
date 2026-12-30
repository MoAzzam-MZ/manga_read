package app.source;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import org.springframework.stereotype.Component;

import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;

import net.minidev.json.JSONObject;
import net.minidev.json.parser.JSONParser;

/**
 * Fetches pages for remote sources. If the HTML contains a Cloudflare challenge
 * marker and a FlareSolverr URL is configured, the request is routed through the
 * solver and retried once. Without a solver URL, challenge pages fail cleanly.
 */
@Component
public class SolverClient {

    // narrow markers only: a bare "cloudflare" substring matches ordinary pages
    // that merely load cdnjs.cloudflare.com assets
    private static final List<String> CLOUDFLARE_MARKERS = List.of(
            "Just a moment", "attention required", "challenge-platform",
            "verify you are human", "/cdn-cgi/");

    private final HttpClient http;
    private final Duration timeout;
    private final URI solverUrl;

    public SolverClient(SourceProperties props) {
        this.http = HttpClient.newBuilder()
                .connectTimeout(props.getSourceTimeout())
                .build();
        this.timeout = props.getSourceTimeout();
        this.solverUrl = props.getSolverUrl() == null || props.getSolverUrl().isBlank()
                ? null : URI.create(props.getSolverUrl());
    }

    /**
     * Fetch a URL, retrying once through FlareSolverr when a Cloudflare challenge
     * is detected. Returns the response body or throws UpstreamFailed/Timeout.
     */
    public String fetch(String url) {
        try {
            String body = get(url);
            if (isChallenge(body)) {
                if (solverUrl == null) {
                    throw new UpstreamFailedException("Cloudflare challenge at " + url + " and no solver configured");
                }
                body = solve(url);
            }
            return body;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UpstreamTimeoutException("Interrupted fetching " + url);
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new UpstreamTimeoutException("Timeout fetching " + url);
        } catch (Exception ex) {
            throw new UpstreamFailedException("Failed fetching " + url + ": " + ex.getMessage());
        }
    }

    private String get(String url) throws Exception {
        URI uri = URI.create(url);
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new UpstreamFailedException("Refusing non-HTTP(S) URL: " + url);
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(timeout)
                .header("User-Agent", "manga-reader/0.1.0")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 500) {
            throw new UpstreamFailedException("Upstream " + response.statusCode() + " for " + url);
        }
        return response.body();
    }

    private String solve(String url) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("cmd", "request.get");
            payload.put("url", url);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(solverUrl)
                    .timeout(Duration.ofMinutes(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JSONObject tree = (JSONObject) new JSONParser().parse(response.body());
            String status = tree.getAsString("status");
            if (!"ok".equals(status)) {
                throw new UpstreamFailedException("FlareSolverr returned status " + status);
            }
            JSONObject solution = (JSONObject) tree.get("solution");
            return solution == null ? "" : solution.getAsString("response");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UpstreamTimeoutException("FlareSolverr interrupted for " + url);
        } catch (Exception ex) {
            throw new UpstreamFailedException("FlareSolverr failed for " + url + ": " + ex.getMessage());
        }
    }

    private static boolean isChallenge(String html) {
        if (html == null) {
            return false;
        }
        String lower = html.toLowerCase();
        return CLOUDFLARE_MARKERS.stream().anyMatch(marker -> lower.contains(marker.toLowerCase()));
    }
}
