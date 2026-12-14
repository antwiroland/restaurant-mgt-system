package com.restaurantmanager.core.notification.email;

import com.restaurantmanager.core.settings.EffectiveSettings;
import com.restaurantmanager.core.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends email through the SMTP server configured in Settings > Mail, read on every send, so a change applies without a
 * restart. While mail is switched off (or has no host) emails are only logged, as before.
 */
@Component
public class SmtpEmailGateway implements EmailGateway {
    private static final Logger log = LoggerFactory.getLogger(SmtpEmailGateway.class);

    private final SettingsService settings;
    private final SmtpMailClient client;

    public SmtpEmailGateway(SettingsService settings, SmtpMailClient client) {
        this.settings = settings;
        this.client = client;
    }

    @Override
    public void send(String to, String subject, String textBody) {
        EffectiveSettings.Mail mail = settings.mail();
        if (!mail.usable()) {
            log.info("Email (mail delivery is off in Settings > Mail) to {} - {}\n{}", to, subject, textBody);
            return;
        }
        client.sendSaved(mail, to, subject, textBody);
    }
}
