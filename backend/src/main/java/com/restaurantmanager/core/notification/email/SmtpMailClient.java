package com.restaurantmanager.core.notification.email;

import com.restaurantmanager.core.settings.EffectiveSettings;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * The SMTP connection behind {@link SmtpEmailGateway}, also used by the "Test connection" and "Send test email" actions
 * in Settings > Mail. Kept apart from the gateway so tests can replace the gateway without losing these actions.
 */
@Component
public class SmtpMailClient {
    private volatile JavaMailSenderImpl sender;
    private volatile long senderVersion = -1;

    /** Sends with the saved settings, reusing the connection setup until they change. */
    public void sendSaved(EffectiveSettings.Mail mail, String to, String subject, String textBody) {
        send(senderFor(mail), mail, to, subject, textBody);
    }

    /** Opens a connection to the server with these values (used by "Test connection"); throws with the reason if it fails. */
    public void testConnection(EffectiveSettings.Mail mail) throws MessagingException {
        build(mail).testConnection();
    }

    /** Sends one message with these values, whether or not they are saved or switched on (used by "Send test email"). */
    public void sendWith(EffectiveSettings.Mail mail, String to, String subject, String textBody) {
        send(build(mail), mail, to, subject, textBody);
    }

    private void send(JavaMailSenderImpl mailSender, EffectiveSettings.Mail mail, String to, String subject, String textBody) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            if (mail.fromName() != null) {
                helper.setFrom(new InternetAddress(mail.fromAddress(), mail.fromName(), StandardCharsets.UTF_8.name()));
            } else {
                helper.setFrom(mail.fromAddress());
            }
            if (mail.replyTo() != null) helper.setReplyTo(mail.replyTo());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(textBody, false);
            mailSender.send(message);
        } catch (MessagingException | UnsupportedEncodingException ex) {
            throw new IllegalStateException("Could not build the email: " + ex.getMessage(), ex);
        }
    }

    private JavaMailSenderImpl senderFor(EffectiveSettings.Mail mail) {
        JavaMailSenderImpl current = sender;
        if (current == null || senderVersion != mail.version()) {
            current = build(mail);
            sender = current;
            senderVersion = mail.version();
        }
        return current;
    }

    static JavaMailSenderImpl build(EffectiveSettings.Mail mail) {
        JavaMailSenderImpl impl = new JavaMailSenderImpl();
        impl.setHost(mail.host());
        impl.setPort(mail.port());
        impl.setDefaultEncoding(StandardCharsets.UTF_8.name());
        if (mail.auth()) {
            impl.setUsername(mail.username());
            impl.setPassword(mail.password());
        }
        Properties p = impl.getJavaMailProperties();
        p.put("mail.smtp.auth", String.valueOf(mail.auth()));
        p.put("mail.smtp.connectiontimeout", "5000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
        switch (mail.security() == null ? "STARTTLS" : mail.security()) {
            case "SSL" -> {
                p.put("mail.smtp.ssl.enable", "true");
                p.put("mail.smtp.ssl.checkserveridentity", "true");
            }
            case "NONE" -> p.put("mail.smtp.starttls.enable", "false");
            default -> {
                p.put("mail.smtp.starttls.enable", "true");
                p.put("mail.smtp.starttls.required", "true");
            }
        }
        return impl;
    }
}
