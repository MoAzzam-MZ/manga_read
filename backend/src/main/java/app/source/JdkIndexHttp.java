package app.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.springframework.stereotype.Component;

/**
 * Real {@link IndexHttp}: GitHub raw index fetches with a descriptive
 * User-Agent and a 10s connect/read timeout.
 */
@Component
public class JdkIndexHttp implements IndexHttp {

    private static final String UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public byte[] get(String url) throws Exception {
        return get(url, null);
    }

    @Override
    public byte[] get(String url, String referer) throws Exception {
        return send(request(url, referer).GET().build());
    }

    @Override
    public byte[] post(String url, String formBody) throws Exception {
        HttpRequest request = request(url, url)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(formBody == null ? "" : formBody))
                .build();
        return send(request);
    }

    private HttpRequest.Builder request(String url, String referer) {
        HttpRequest.Builder b = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", UA);
        if (referer != null) {
            b.header("Referer", referer);
        }
        return b;
    }

    private byte[] send(HttpRequest request) throws Exception {
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() >= 400) {
            throw new IOException("HTTP " + response.statusCode() + " for " + request.uri());
        }
        return response.body();
    }
}
