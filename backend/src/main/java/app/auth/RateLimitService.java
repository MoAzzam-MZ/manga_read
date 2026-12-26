package app.auth;

import java.time.Instant;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

import org.springframework.stereotype.Component;

import app.common.exceptions.RateLimitedException;

/**
 * Per-remote-address expiring window rate limiter, used only for {@code POST /auth/login}.
 * Default: 5 attempts per 60 seconds, timestamps older than the window are dropped.
 */
@Component
public class RateLimitService {

    private static final int MAX_ATTEMPTS = 5;
    private static final long WINDOW_SECONDS = 60;

    private final ConcurrentHashMap<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    /** For tests: clears recorded attempts so each test starts from an empty window. */
    void clear() {
        this.attempts.clear();
    }

    public void check(String remoteAddr) {
        String ip = remoteAddr == null ? "unknown" : remoteAddr;
        System.out.println("AUTH_DEBUG rateLimit check ip=" + ip);
        Deque<Instant> timestamps = this.attempts.computeIfAbsent(ip, ignored -> new ConcurrentLinkedDeque<>());
        Instant cutoff = Instant.now().minusSeconds(WINDOW_SECONDS);
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.getFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_ATTEMPTS) {
                System.out.println("AUTH_DEBUG rateLimit EXCEEDED ip=" + ip + " size=" + timestamps.size());
                throw new RateLimitedException("Too many login attempts for " + ip + ". Try again later.");
            }
            timestamps.addLast(Instant.now());
        }
    }
}
