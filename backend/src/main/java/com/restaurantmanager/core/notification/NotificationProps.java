package com.restaurantmanager.core.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Technical endpoints of the messaging providers (deployment-level). Which provider is used, its credentials, the
 * sender ID and the default country code are restaurant settings (Settings > Notifications).
 */
@ConfigurationProperties(prefix = "notifications")
public class NotificationProps {
    private final WhatsApp whatsapp = new WhatsApp();
    private final Sms sms = new Sms();

    public WhatsApp getWhatsapp() { return whatsapp; }
    public Sms getSms() { return sms; }

    public static class WhatsApp {
        private String apiBaseUrl = "https://graph.facebook.com";
        private String apiVersion = "v20.0";

        public String getApiBaseUrl() { return apiBaseUrl; }
        public void setApiBaseUrl(String apiBaseUrl) { this.apiBaseUrl = apiBaseUrl; }
        public String getApiVersion() { return apiVersion; }
        public void setApiVersion(String apiVersion) { this.apiVersion = apiVersion; }
    }

    public static class Sms {
        private String hubtelBaseUrl = "https://smsc.hubtel.com/v1/messages/send";
        private String arkeselBaseUrl = "https://sms.arkesel.com/api/v2/sms/send";

        public String getHubtelBaseUrl() { return hubtelBaseUrl; }
        public void setHubtelBaseUrl(String hubtelBaseUrl) { this.hubtelBaseUrl = hubtelBaseUrl; }
        public String getArkeselBaseUrl() { return arkeselBaseUrl; }
        public void setArkeselBaseUrl(String arkeselBaseUrl) { this.arkeselBaseUrl = arkeselBaseUrl; }
    }
}
