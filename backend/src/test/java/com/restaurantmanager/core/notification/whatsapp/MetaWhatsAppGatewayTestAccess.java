package com.restaurantmanager.core.notification.whatsapp;

import org.springframework.web.client.RestClient;

public final class MetaWhatsAppGatewayTestAccess {
    private MetaWhatsAppGatewayTestAccess() {
    }

    public static WhatsAppGateway create(String phoneNumberId, String templateName, RestClient restClient) {
        return new MetaWhatsAppGateway(new MetaWhatsAppGateway.Config("v20.0", phoneNumberId, templateName, "en", "233"), restClient);
    }
}
