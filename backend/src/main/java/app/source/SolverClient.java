package app.source;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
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
    private final long maxResponseBytes;

    public SolverClient(SourceProperties props) {
        this.http = HttpClient.newBuilder()
                .connectTimeout(props.getSourceTimeout())
                .build();
        this.timeout = props.getSourceTimeout();
        this.solverUrl = props.getSolverUrl() == null || props.getSolverUrl().isBlank()
                ? null : URI.create(props.getSolverUrl());
        this.maxResponseBytes = props.getMaxResponseMb() * 1024L * 1024L;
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
        assertPublicHost(uri);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(timeout)
                .header("User-Agent", "manga-reader/0.1.0")
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() >= 500) {
                throw new UpstreamFailedException("Upstream " + response.statusCode() + " for " + url);
            }
            return new String(readLimited(body, maxResponseBytes), StandardCharsets.UTF_8);
        }
    }

    /**
     * Rejects loopback, private, link-local, multicast and CGNAT targets so a
     * remote source can never be pointed at the local network.
     * shortcut: DNS is checked before the request, not the connected peer, so a
     * rebinding resolver could still slip a private IP in; upgrade to a custom
     * resolver or socket-level check if remote sources become untrusted input.
     */
    private static void assertPublicHost(URI uri) {
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new UpstreamFailedException("Missing host in " + uri);
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new UpstreamFailedException("Cannot resolve " + host);
        }
        for (InetAddress address : addresses) {
            if (isPrivate(address)) {
                throw new UpstreamFailedException("Refusing non-public address " + address.getHostAddress() + " for " + uri);
            }
        }
    }

    private static boolean isPrivate(InetAddress a) {
        if (a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return first == 0 || first >= 240 // this-network and reserved
                    || (first == 100 && second >= 64 && second <= 127); // CGNAT
        }
        return (b[0] & 0xfe) == 0xfc; // IPv6 unique local fc00::/7
    }

    /** Reads a body, throwing instead of buffering once the cap is exceeded. */
    static byte[] readLimited(InputStream in, long max) throws IOException {
        byte[] data = in.readNBytes((int) Math.min(max + 1, Integer.MAX_VALUE));
        if (data.length > max) {
            throw new IOException("Response exceeds " + max + " bytes");
        }
        return data;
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
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            String body;
            try (InputStream stream = response.body()) {
                body = new String(readLimited(stream, maxResponseBytes), StandardCharsets.UTF_8);
            }
            JSONObject tree = (JSONObject) new JSONParser().parse(body);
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
