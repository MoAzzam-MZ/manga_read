package app.source;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import app.common.exceptions.UpstreamFailedException;

class CircuitBreakerTest {

    @Test
    void threeFailuresTripTheBreaker() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.recordFailure();
        breaker.recordFailure();
        breaker.recordFailure();
        assertThrows(UpstreamFailedException.class, breaker::before);
    }

    @Test
    void twoFailuresDoNotTrip() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.recordFailure();
        breaker.recordFailure();
        assertDoesNotThrow(breaker::before);
    }

    @Test
    void successResetsBreaker() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.recordFailure();
        breaker.recordSuccess();
        assertDoesNotThrow(breaker::before);
    }

    @Test
    void tripBlocksBefore() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.trip();
        assertThrows(UpstreamFailedException.class, breaker::before);
    }

    @Test
    void allowProbeLetsOneThrough() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.trip();
        breaker.allowProbe();
        // half-open: the probe goes through, further requests are rejected until it reports
        assertDoesNotThrow(breaker::before);
        assertThrows(UpstreamFailedException.class, breaker::before);
    }

    @Test
    void probeSuccessClosesBreaker() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.trip();
        breaker.allowProbe();
        assertDoesNotThrow(breaker::before);
        breaker.recordSuccess();
        assertDoesNotThrow(breaker::before);
    }

    @Test
    void failureDuringProbeReDegrades() {
        CircuitBreaker breaker = new CircuitBreaker();
        breaker.trip();
        breaker.allowProbe();
        assertDoesNotThrow(breaker::before);
        breaker.recordFailure();
        assertThrows(UpstreamFailedException.class, breaker::before);
    }
}
