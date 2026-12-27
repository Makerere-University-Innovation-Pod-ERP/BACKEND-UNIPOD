package org.unipod.unipoderpbackend.service.notification;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetEmailTest {
    @Test
    void putsEveryDigitOnItsOwnTileAndNamesTheExpiry() {
        String html = PasswordResetEmail.html("402917", 10);

        for (char digit : "402917".toCharArray()) {
            assertTrue(html.contains(">" + digit + "</td>"));
        }
        assertTrue(html.contains("Expires in 10 minutes"));
        assertFalse(html.contains("<script"));
        assertFalse(html.contains("%"+"1$s")); // every placeholder was filled
    }

    @Test
    void refusesAnythingButSixDigits() {
        assertThrows(IllegalArgumentException.class, () -> PasswordResetEmail.html("12ab56", 10));
        assertThrows(IllegalArgumentException.class, () -> PasswordResetEmail.html("<b>1", 10));
    }

    @Test
    void smtpSendsOneMultipartMessageWithBothParts() throws Exception {
        JavaMailSender javaMail = mock(JavaMailSender.class);
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMail.createMimeMessage()).thenReturn(mime);
        SimpleMailMessage plain = new SimpleMailMessage();
        plain.setFrom("noreply@example.org");
        plain.setTo("officer@example.org");
        plain.setSubject("Your code");
        plain.setText("Your code is 402917");

        new SmtpEmailSender(javaMail, "smtp.example.org").send(plain, PasswordResetEmail.html("402917", 10));

        verify(javaMail).send(mime);
        mime.saveChanges();
        assertEquals("Your code", mime.getSubject());
        assertTrue(mime.getContentType().startsWith("multipart/"));
    }

    @Test
    void otherSendersFallBackToPlainText() {
        SimpleMailMessage[] sent = new SimpleMailMessage[1];
        EmailSender sender = message -> sent[0] = message;
        SimpleMailMessage plain = new SimpleMailMessage();
        plain.setText("hello");

        sender.send(plain, "<p>hello</p>");

        assertEquals("hello", sent[0].getText());
    }
}
