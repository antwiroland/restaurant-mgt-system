package com.restaurantmanager.core.notification.whatsapp;

import com.restaurantmanager.core.notification.PhoneNumbers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * WhatsApp Cloud API gateway (Settings > Notifications, WhatsApp provider "Meta").
 * Sends free-form text, or an approved template when a template name is set
 * (required for business-initiated messages outside the 24h customer-service window).
 */
public class MetaWhatsAppGateway implements WhatsAppGateway {
    /** Where and how to send (the access token goes only into the Authorization header). */
    public record Config(String apiVersion, String phoneNumberId, String templateName, String templateLanguage, String defaultCountryCode) {
    }

    private final RestClient restClient;
    private final Config props;

    public MetaWhatsAppGateway(String apiBaseUrl, String accessToken, Config config) {
        this(config, RestClient.builder()
                .baseUrl(apiBaseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build());
    }

    MetaWhatsAppGateway(Config config, RestClient restClient) {
        this.props = config;
        this.restClient = restClient;
    }

    @Override
    public void send(String phone, String message) {
        restClient.post()
                .uri("/{version}/{phoneNumberId}/messages", props.apiVersion(), props.phoneNumberId())
                .body(buildPayload(PhoneNumbers.toInternational(phone, props.defaultCountryCode()), message))
                .retrieve()
                .toBodilessEntity();
    }

    Map<String, Object> buildPayload(String to, String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("messaging_product", "whatsapp");
        payload.put("to", to);
        if (props.templateName() != null && !props.templateName().isBlank()) {
            payload.put("type", "template");
            payload.put("template", Map.of(
                    "name", props.templateName(),
                    "language", Map.of("code", props.templateLanguage() == null ? "en" : props.templateLanguage()),
                    "components", List.of(Map.of(
                            "type", "body",
                            "parameters", List.of(Map.of("type", "text", "text", message))
                    ))
            ));
        } else {
            payload.put("type", "text");
            payload.put("text", Map.of("preview_url", true, "body", message));
        }
        return payload;
    }
}
