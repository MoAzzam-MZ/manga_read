package app.common;

import app.common.exceptions.DuplicateResourceException;
import app.common.exceptions.NotFoundException;
import app.common.exceptions.RateLimitedException;
import app.common.exceptions.UpstreamFailedException;
import app.common.exceptions.UpstreamTimeoutException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;

/**
 * Maps failures to RFC 9457 ProblemDetail responses.
 *
 * Statuses per spec: 400 validation, 401, 403 CSRF, 404, 409 duplicate,
 * 429, 502 upstream failed, 504 upstream timeout.
 *
 * <p>Custom exceptions are thrown by later phases (auth, sources, library).
 * Standard Spring exceptions are mapped here so controllers never invent
 * error shapes.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private ProblemDetail problem(HttpStatus status, String title, String detail, URI type) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setTitle(title);
        pd.setType(type);
        return pd;
    }

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail handleNotFound(NotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage(),
                URI.create("https://manga.reader/problem/not-found"));
    }

    @ExceptionHandler(DuplicateResourceException.class)
    ProblemDetail handleDuplicate(DuplicateResourceException ex) {
        return problem(HttpStatus.CONFLICT, "Duplicate", ex.getMessage(),
                URI.create("https://manga.reader/problem/duplicate"));
    }

    // unique-constraint race losers (concurrent duplicate POST /library or
    // category rename) arrive here, not as DuplicateResourceException
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex) {
        return problem(HttpStatus.CONFLICT, "Duplicate", "Resource already exists",
                URI.create("https://manga.reader/problem/duplicate"));
    }

    @ExceptionHandler(RateLimitedException.class)
    ProblemDetail handleRateLimited(RateLimitedException ex) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "Rate Limited", ex.getMessage(),
                URI.create("https://manga.reader/problem/rate-limited"));
    }

    @ExceptionHandler(UpstreamFailedException.class)
    ProblemDetail handleUpstreamFailed(UpstreamFailedException ex) {
        return problem(HttpStatus.BAD_GATEWAY, "Upstream Failed", ex.getMessage(),
                URI.create("https://manga.reader/problem/upstream-failed"));
    }

    @ExceptionHandler(UpstreamTimeoutException.class)
    ProblemDetail handleUpstreamTimeout(UpstreamTimeoutException ex) {
        return problem(HttpStatus.GATEWAY_TIMEOUT, "Upstream Timeout", ex.getMessage(),
                URI.create("https://manga.reader/problem/upstream-timeout"));
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                ex.getMessage(), URI.create("https://manga.reader/problem/internal"));
    }

    // Spring's own 400s (ResponseStatusException, unreadable body, bad params)
    // build a ProblemDetail with no type; give them one like the handlers above
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body,
                                                             HttpHeaders headers, HttpStatusCode statusCode,
                                                             WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail pd && pd.getType() == null) {
            URI type = switch (statusCode.value()) {
                case 400 -> URI.create("https://manga.reader/problem/bad-request");
                case 409 -> URI.create("https://manga.reader/problem/duplicate");
                default -> null;
            };
            if (type != null) {
                pd.setType(type);
            }
        }
        return response;
    }
}
