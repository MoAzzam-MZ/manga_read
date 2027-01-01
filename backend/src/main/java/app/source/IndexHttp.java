package app.source;

/**
 * Fetches raw index bytes. Separated from {@link IndexFetcher} so tests can
 * simulate GitHub being up, down, 500, or slow without touching the network.
 */
public interface IndexHttp {
    byte[] get(String url) throws Exception;

    /** GET with a Referer header: several image hosts refuse a referer-less request. */
    default byte[] get(String url, String referer) throws Exception {
        return get(url);
    }

    /** POST a form body (WordPress Madara lists its chapters this way). */
    default byte[] post(String url, String formBody) throws Exception {
        throw new UnsupportedOperationException("POST is not supported by this IndexHttp");
    }
}
