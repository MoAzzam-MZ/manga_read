package app.source;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import app.common.exceptions.UpstreamFailedException;

/**
 * Plain unit tests for {@link SolverClient}: no Spring, no network. The scheme
 * guard rejects before any HTTP connection is attempted.
 */
class SolverClientTest {

    private SolverClient client() {
        SourceProperties props = new SourceProperties();
        props.setSolverUrl("http://localhost:8191/v1");
        return new SolverClient(props);
    }

    @Test
    void nonHttpSchemeIsRejectedWithoutFetching() {
        SolverClient client = client();
        assertThrows(UpstreamFailedException.class, () -> client.fetch("file:///etc/passwd"));
        assertThrows(UpstreamFailedException.class, () -> client.fetch("ftp://example.com/index"));
    }
}
