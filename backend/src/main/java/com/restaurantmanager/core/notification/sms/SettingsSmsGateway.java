package com.restaurantmanager.core.notification.sms;

import com.restaurantmanager.core.notification.NotificationProps;
import com.restaurantmanager.core.settings.EffectiveSettings;
import com.restaurantmanager.core.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Sends SMS through the provider chosen in Settings > Notifications (Hubtel, Arkesel, or log only), read on every
 * send so a change applies without a restart. OTP codes and reservation messages go through here.
 */
@Component
@EnableConfigurationProperties(NotificationProps.class)
public class SettingsSmsGateway implements SmsGateway {
    private static final Logger log = LoggerFactory.getLogger(SettingsSmsGateway.class);

    private final SettingsService settings;
    private final NotificationProps props;
    private volatile SmsGateway delegate;
    private volatile long delegateVersion = -1;

    public SettingsSmsGateway(SettingsService settings, NotificationProps props) {
        this.settings = settings;
        this.props = props;
    }

    @Override
    public void send(String phone, String message) {
        current().send(phone, message);
    }

    private SmsGateway current() {
        EffectiveSettings.Notifications n = settings.notifications();
        SmsGateway gateway = delegate;
        if (gateway != null && delegateVersion == n.version()) return gateway;
        gateway = switch (n.smsProvider()) {
            case "HUBTEL" -> HttpSmsGateways.hubtel(props.getSms().getHubtelBaseUrl(), n.hubtelClientId(), n.hubtelClientSecret(),
                    n.smsSenderId(), n.defaultCountryCode());
            case "ARKESEL" -> HttpSmsGateways.arkesel(props.getSms().getArkeselBaseUrl(), n.arkeselApiKey(), n.smsSenderId(),
                    n.defaultCountryCode());
            default -> (p, message) -> log.info("SMS (not delivered: SMS is set to log only in Settings > Notifications) to {}: {}", p, message);
        };
        delegate = gateway;
        delegateVersion = n.version();
        return gateway;
    }
}
