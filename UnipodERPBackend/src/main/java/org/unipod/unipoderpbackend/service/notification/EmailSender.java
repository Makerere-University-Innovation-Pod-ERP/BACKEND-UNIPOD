package org.unipod.unipoderpbackend.service.notification;

import org.springframework.mail.SimpleMailMessage;

@FunctionalInterface
public interface EmailSender {
    void send(SimpleMailMessage message);

    /** The same email with a designed HTML version. Senders that cannot do HTML just send the plain text. */
    default void send(SimpleMailMessage message, String html) {
        send(message);
    }
}
