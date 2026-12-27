package app.source;

import app.common.exceptions.UpstreamFailedException;

import java.time.Instant;

/**
 * Per-source circuit breaker: 3 consecutive failures mark the source degraded for
 * 10 minutes, after which exactly one probe request is allowed. Thread-safe.
 */
public class CircuitBreaker {

    private static final int FAILURE_LIMIT = 3;
    private static final long DEGRADED_MINUTES = 10;

    private int failures;
    private Instant degradedUntil = Instant.MIN;
    private boolean probing;

    public synchronized void before() {
        Instant now = Instant.now();
        if (now.isBefore(degradedUntil)) {
            throw new UpstreamFailedException("source degraded");
        }
        if (now.isAfter(degradedUntil) && probing) {
            // The probe request is allowed through exactly once.
            probing = false;
        }
    }

    public synchronized void recordFailure() {
        failures++;
        if (probing || failures >= FAILURE_LIMIT) {
            degradedUntil = Instant.now().plusSeconds(DEGRADED_MINUTES * 60);
            probing = false;
        }
    }

    public synchronized void recordSuccess() {
        failures = 0;
        probing = false;
        degradedUntil = Instant.MIN;
    }

    /**
     * Test-only: trip the breaker immediately so the next {@link #before()} is rejected.
     */
    synchronized void trip() {
        degradedUntil = Instant.now().plusSeconds(DEGRADED_MINUTES * 60);
        failures = FAILURE_LIMIT;
    }

    /**
     * Test-only: allow the next {@link #before()} as a single probe.
     */
    synchronized void allowProbe() {
        probing = true;
        degradedUntil = Instant.MIN;
    }
}
