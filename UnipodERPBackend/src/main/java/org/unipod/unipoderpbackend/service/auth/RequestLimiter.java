package org.unipod.unipoderpbackend.service.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Sliding-window limit on how often one key (an address, an email) may do something: at most `max` times in
 * any `window`. Kept in memory, so it resets on restart and counts per server instance; that is enough to
 * stop guessing and spamming.
 */
@Component
public class RequestLimiter {
    private static final int SWEEP_ABOVE = 10_000;

    private final Clock clock;
    private final Map<String, Deque<Instant>> hits = new HashMap<>();

    public RequestLimiter(Clock clock) {
        this.clock = clock;
    }

    /** Counts this attempt, or refuses it with 429 when the key has used up its allowance. */
    public synchronized void check(String key, int max, Duration window) {
        Instant now = clock.instant();
        Instant since = now.minus(window);
        if (hits.size() > SWEEP_ABOVE) {
            hits.values().removeIf(times -> times.isEmpty() || times.peekLast().isBefore(since));
        }
        Deque<Instant> times = hits.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        while (!times.isEmpty() && !times.peekFirst().isAfter(since)) {
            times.pollFirst();
        }
        if (times.size() >= max) {
            long minutes = Math.max(1, Duration.between(now, times.peekFirst().plus(window)).toMinutes() + 1);
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many attempts. Try again in about " + minutes + (minutes == 1 ? " minute." : " minutes.")
            );
        }
        times.addLast(now);
    }
}
