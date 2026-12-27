package org.unipod.unipoderpbackend.service.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.mail.javamail.JavaMailSender;

public class SmtpEmailSender implements EmailSender {
    private final JavaMailSender mailSender;

    public SmtpEmailSender(JavaMailSender mailSender, String mailHost) {
        if (mailHost == null || mailHost.isBlank()) {
            throw new IllegalStateException("SMTP_HOST must be configured when NOTIFICATION_EMAIL_PROVIDER is smtp.");
        }
        this.mailSender = mailSender;
    }

    @Override
    public void send(SimpleMailMessage message) {
        mailSender.send(message);
    }

    /** One email with a plain-text part and an HTML part; the reader's mail app shows the best it can. */
    @Override
    public void send(SimpleMailMessage message, String html) {
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, "UTF-8");
            helper.setFrom(message.getFrom());
            helper.setTo(message.getTo());
            helper.setSubject(message.getSubject());
            helper.setText(message.getText(), html);
        } catch (MessagingException exception) {
            throw new MailPreparationException(exception);
        }
        mailSender.send(mime);
    }
}
