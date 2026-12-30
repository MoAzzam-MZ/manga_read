package app.source;

/**
 * Fetches raw index bytes. Separated from {@link IndexFetcher} so tests can
 * simulate GitHub being up, down, 500, or slow without touching the network.
 */
public interface IndexHttp {
    byte[] get(String url) throws Exception;
}
