package app.source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;

import app.common.exceptions.UpstreamFailedException;

/**
 * Plain unit tests for {@link SolverClient}: no Spring, no network. The scheme
 * and address guards reject before any HTTP connection is attempted.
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

    @Test
    void loopbackAndPrivateAddressesAreRejected() {
        SolverClient client = client();
        for (String url : new String[] {
                "http://127.0.0.1/",
                "http://localhost/",
                "http://[::1]/",
                "http://10.0.0.1/",
                "http://172.16.0.1/",
                "http://192.168.1.1/",
                "http://169.254.169.254/latest/meta-data/",
                "http://100.64.0.1/",
                "https://0.0.0.0/",
        }) {
            assertThrows(UpstreamFailedException.class, () -> client.fetch(url), url);
        }
    }

    @Test
    void responseBodyOverCapIsRejected() {
        byte[] tooBig = new byte[11];
        assertThrows(IOException.class,
                () -> SolverClient.readLimited(new ByteArrayInputStream(tooBig), 10));
    }

    @Test
    void responseBodyAtCapIsAccepted() throws Exception {
        byte[] exact = new byte[] {1, 2, 3, 4};
        assertArrayEquals(exact, SolverClient.readLimited(new ByteArrayInputStream(exact), 4));
    }
}
