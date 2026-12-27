package org.unipod.unipoderpbackend.service.auth;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.unipod.unipoderpbackend.dto.auth.ResetPasswordRequest;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.auth.PasswordResetCode;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.auth.PasswordResetCodeRepository;
import org.unipod.unipoderpbackend.repository.submission.NotificationOutbox;
import org.unipod.unipoderpbackend.service.notification.NotificationService;

/**
 * "Forgot password" with a 6-digit one-time code. The code is emailed to the account, and shown to
 * administrators in their notifications so they can help someone who cannot get the email. It is never
 * returned to whoever asked for it, so knowing an email address is not enough to take the account.
 *
 * Safeguards: 10 minutes to use it, 5 wrong guesses and it is gone, one new code a minute per account,
 * and only a hash is stored. Only an existing, active account can ask for a code (anything else is a 404);
 * the controller limits how often an address or an email may ask, so this cannot be used to trawl for accounts.
 */
@Service
public class PasswordResetCodeService {
    static final Duration TTL = Duration.ofMinutes(10);
    static final Duration COOLDOWN = Duration.ofSeconds(60);
    static final int MAX_WRONG_GUESSES = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ApiUserRepository users;
    private final PasswordResetCodeRepository codes;
    private final PasswordEncoder passwordEncoder;
    private final NotificationOutbox outbox;
    private final NotificationService notifications;
    private final SessionService sessions;
    private final Clock clock;

    public PasswordResetCodeService(
            ApiUserRepository users,
            PasswordResetCodeRepository codes,
            PasswordEncoder passwordEncoder,
            NotificationOutbox outbox,
            NotificationService notifications,
            SessionService sessions,
            Clock clock
    ) {
        this.users = users;
        this.codes = codes;
        this.passwordEncoder = passwordEncoder;
        this.outbox = outbox;
        this.notifications = notifications;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional
    public void request(String email) {
        ApiUser user = users.findByEmailIgnoreCase(normalise(email))
                .filter(ApiUser::isEnabled)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "No account uses that email address."));
        Instant now = clock.instant();
        PasswordResetCode existing = codes.findById(user.getId()).orElse(null);
        if (existing != null && existing.getCreatedAt().plus(COOLDOWN).isAfter(now)) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS, "A code was just sent. Wait a minute before asking for another.");
        }
        String code = newCode();
        Instant expiresAt = now.plus(TTL);
        codes.save(new PasswordResetCode(user.getId(), passwordEncoder.encode(code), now, expiresAt));
        if (outbox != null) {
            outbox.recordPasswordResetCode(user.getId(), user.getEmail(), code, expiresAt, now);
        }
        notifyAdministrators(user, code);
    }

    /** Wrong guesses are kept even though the request fails, so the limit cannot be dodged. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public UUID reset(ResetPasswordRequest request) {
        Instant now = clock.instant();
        ApiUser user = users.findByEmailIgnoreCase(normalise(request.email()))
                .filter(ApiUser::isEnabled)
                .orElseThrow(PasswordResetCodeService::invalid);
        PasswordResetCode row = codes.findById(user.getId()).orElseThrow(PasswordResetCodeService::invalid);
        if (!row.getExpiresAt().isAfter(now)) {
            codes.delete(row);
            throw invalid();
        }
        if (!passwordEncoder.matches(request.code().trim(), row.getCodeHash())) {
            row.recordWrongGuess();
            if (row.getAttempts() >= MAX_WRONG_GUESSES) {
                codes.delete(row);
            } else {
                codes.save(row);
            }
            throw invalid();
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "The new password must be different from the current password.");
        }
        user.changePassword(passwordEncoder.encode(request.newPassword()), now);
        users.save(user);
        codes.delete(row);
        sessions.endAllSessions(user.getId());
        return user.getId();
    }

    private void notifyAdministrators(ApiUser user, String code) {
        Set<String> admins = users.findAllByRoleInAndEnabledTrue(Set.of(ApiUserRole.ADMINISTRATOR)).stream()
                .map(ApiUser::getEmail)
                .collect(Collectors.toSet());
        if (admins.isEmpty()) {
            return;
        }
        notifications.publish(new NotificationEvent(
                NotificationType.PASSWORD_RESET_REQUESTED,
                admins,
                "Password reset requested: " + user.getEmail(),
                "Reset code " + code + " for " + user.getEmail() + ", valid for "
                        + TTL.toMinutes() + " minutes. It was also emailed to them; pass it on only to them.",
                "user",
                user.getId()
        ));
    }

    private static String newCode() {
        return String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
    }

    private static String normalise(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "The code is invalid or has expired.");
    }
}
