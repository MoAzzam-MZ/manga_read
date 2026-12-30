package app.source;

import app.common.exceptions.UpstreamFailedException;

import java.time.Instant;

/**
 * Per-source circuit breaker: 3 consecutive failures mark the source degraded for
 * 10 minutes, after which exactly one probe request is allowed (half-open) until
 * it succeeds or fails. Thread-safe.
 */
public class CircuitBreaker {

    private static final int FAILURE_LIMIT = 3;
    private static final long DEGRADED_MINUTES = 10;

    private int failures;
    private Instant degradedUntil = Instant.MIN;
    private boolean probeInFlight;

    public synchronized void before() {
        Instant now = Instant.now();
        if (now.isBefore(degradedUntil)) {
            throw new UpstreamFailedException("source degraded");
        }
        if (failures >= FAILURE_LIMIT) {
            // half-open: exactly one probe until it succeeds or fails
            if (probeInFlight) {
                throw new UpstreamFailedException("probe already in flight");
            }
            probeInFlight = true;
        }
    }

    public synchronized void recordFailure() {
        failures++;
        probeInFlight = false;
        if (failures >= FAILURE_LIMIT) {
            degradedUntil = Instant.now().plusSeconds(DEGRADED_MINUTES * 60);
        }
    }

    public synchronized void recordSuccess() {
        failures = 0;
        probeInFlight = false;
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
     * Test-only: move straight to half-open so the next {@link #before()} is a single probe.
     */
    synchronized void allowProbe() {
        probeInFlight = false;
        degradedUntil = Instant.MIN;
        failures = FAILURE_LIMIT;
    }
}
