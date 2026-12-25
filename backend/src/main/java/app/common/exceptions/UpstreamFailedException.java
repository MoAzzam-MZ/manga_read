package app.common.exceptions;

public class UpstreamFailedException extends RuntimeException {
    public UpstreamFailedException(String message) {
        super(message);
    }
}
