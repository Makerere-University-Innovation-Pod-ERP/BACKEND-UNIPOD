package org.unipod.unipoderpbackend.service.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RequestLimiterTest {
    private Instant now = Instant.parse("2026-12-27T10:00:00Z");
    private final RequestLimiter limiter = new RequestLimiter(new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });
    private static final Duration WINDOW = Duration.ofMinutes(15);

    @Test
    void allowsFiveThenRefusesTheSixthWith429() {
        for (int i = 0; i < 5; i++) {
            limiter.check("ip:1", 5, WINDOW);
        }
        ResponseStatusException refused = assertThrows(ResponseStatusException.class, () -> limiter.check("ip:1", 5, WINDOW));
        assertEquals(429, refused.getStatusCode().value());
    }

    @Test
    void keysDoNotShareAnAllowance() {
        for (int i = 0; i < 5; i++) {
            limiter.check("ip:1", 5, WINDOW);
        }
        assertDoesNotThrow(() -> limiter.check("ip:2", 5, WINDOW));
    }

    @Test
    void theAllowanceComesBackAsTheWindowSlides() {
        for (int i = 0; i < 5; i++) {
            limiter.check("ip:1", 5, WINDOW);
        }
        now = now.plus(WINDOW).plusSeconds(1);
        assertDoesNotThrow(() -> limiter.check("ip:1", 5, WINDOW));
    }

    @Test
    void refusedAttemptsDoNotExtendTheWait() {
        for (int i = 0; i < 5; i++) {
            limiter.check("ip:1", 5, WINDOW);
        }
        now = now.plusSeconds(60);
        assertThrows(ResponseStatusException.class, () -> limiter.check("ip:1", 5, WINDOW));
        now = Instant.parse("2026-12-27T10:15:01Z");
        assertDoesNotThrow(() -> limiter.check("ip:1", 5, WINDOW));
    }
}
