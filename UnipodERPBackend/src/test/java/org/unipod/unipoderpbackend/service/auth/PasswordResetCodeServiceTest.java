package org.unipod.unipoderpbackend.service.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.unipod.unipoderpbackend.dto.auth.ResetPasswordRequest;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.PasswordResetCode;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.auth.PasswordResetCodeRepository;
import org.unipod.unipoderpbackend.repository.submission.NotificationOutbox;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetCodeServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-27T10:00:00Z");
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String EMAIL = "officer@example.org";

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final ApiUserRepository users = mock(ApiUserRepository.class);
    private final PasswordResetCodeRepository codes = mock(PasswordResetCodeRepository.class);
    private final NotificationOutbox outbox = mock(NotificationOutbox.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final SessionService sessions = mock(SessionService.class);
    private final ApiUser user = mock(ApiUser.class);
    private final AtomicReference<PasswordResetCode> stored = new AtomicReference<>();
    private Instant now = NOW;

    private final PasswordResetCodeService service;

    PasswordResetCodeServiceTest() {
        when(user.getId()).thenReturn(USER_ID);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.isEnabled()).thenReturn(true);
        when(user.getPasswordHash()).thenReturn(encoder.encode("Current-password-1"));
        when(users.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        ApiUser admin = mock(ApiUser.class);
        when(admin.getEmail()).thenReturn("admin@example.org");
        when(users.findAllByRoleInAndEnabledTrue(any())).thenReturn(List.of(admin));
        when(codes.findById(USER_ID)).thenAnswer(call -> Optional.ofNullable(stored.get()));
        when(codes.save(any(PasswordResetCode.class))).thenAnswer(call -> {
            stored.set(call.getArgument(0));
            return call.getArgument(0);
        });
        org.mockito.Mockito.doAnswer(call -> {
            stored.set(null);
            return null;
        }).when(codes).delete(any(PasswordResetCode.class));
        Clock clock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        service = new PasswordResetCodeService(users, codes, encoder, outbox, notifications, sessions, clock);
    }

    private String requestCode() {
        service.request(EMAIL);
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(outbox).recordPasswordResetCode(eq(USER_ID), eq(EMAIL), code.capture(), any(), any());
        return code.getValue();
    }

    private ResetPasswordRequest reset(String code) {
        return new ResetPasswordRequest(EMAIL, code, "A-brand-new-password-2");
    }

    @Test
    void emailsASixDigitCodeAndTellsAdministratorsButStoresOnlyAHash() {
        String code = requestCode();

        assertTrue(code.matches("\\d{6}"));
        assertTrue(encoder.matches(code, stored.get().getCodeHash()));
        assertEquals(NOW.plus(Duration.ofMinutes(10)), stored.get().getExpiresAt());
        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(notifications).publish(event.capture());
        assertTrue(event.getValue().recipients().contains("admin@example.org"));
        assertTrue(event.getValue().body().contains(code));
    }

    @Test
    void refusesAnUnknownEmailWith404() {
        ResponseStatusException refused = assertThrows(ResponseStatusException.class, () -> service.request("nobody@example.org"));

        assertEquals(404, refused.getStatusCode().value());
        verify(outbox, never()).recordPasswordResetCode(any(), anyString(), anyString(), any(), any());
        verify(notifications, never()).publish(any());
    }

    @Test
    void asksForANewCodeOnlyOncePerMinute() {
        service.request(EMAIL);
        now = NOW.plusSeconds(30);
        assertEquals(429, assertThrows(ResponseStatusException.class, () -> service.request(EMAIL)).getStatusCode().value());

        verify(outbox, org.mockito.Mockito.times(1)).recordPasswordResetCode(any(), anyString(), anyString(), any(), any());
        now = NOW.plusSeconds(61);
        service.request(EMAIL);
        verify(outbox, org.mockito.Mockito.times(2)).recordPasswordResetCode(any(), anyString(), anyString(), any(), any());
    }

    @Test
    void theRightCodeChangesThePasswordOnceAndEndsOtherSessions() {
        String code = requestCode();

        service.reset(reset(code));

        verify(user).changePassword(anyString(), eq(NOW));
        verify(sessions).endAllSessions(USER_ID);
        assertThrows(ResponseStatusException.class, () -> service.reset(reset(code))); // single use
    }

    @Test
    void aWrongCodeIsRefusedAndTheFifthWrongGuessKillsTheCode() {
        String code = requestCode();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 5; i++) {
            assertThrows(ResponseStatusException.class, () -> service.reset(reset(wrong)));
        }

        assertThrows(ResponseStatusException.class, () -> service.reset(reset(code))); // even the right one now
        verify(user, never()).changePassword(anyString(), any());
    }

    @Test
    void anExpiredCodeIsRefused() {
        String code = requestCode();
        now = NOW.plus(Duration.ofMinutes(11));

        assertThrows(ResponseStatusException.class, () -> service.reset(reset(code)));
        verify(user, never()).changePassword(anyString(), any());
    }

    @Test
    void theNewPasswordMustDifferFromTheCurrentOne() {
        String code = requestCode();

        assertThrows(ResponseStatusException.class,
                () -> service.reset(new ResetPasswordRequest(EMAIL, code, "Current-password-1")));
        verify(user, never()).changePassword(anyString(), any());
    }
}
