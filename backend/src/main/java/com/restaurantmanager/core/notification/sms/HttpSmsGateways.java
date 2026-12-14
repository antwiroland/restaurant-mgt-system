package com.restaurantmanager.core.notification.sms;

import com.restaurantmanager.core.notification.PhoneNumbers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;

/** HTTP SMS providers, built by {@link SettingsSmsGateway} from Settings > Notifications. */
public final class HttpSmsGateways {
    private HttpSmsGateways() {
    }

    /** Hubtel Quick Send API. */
    public static SmsGateway hubtel(String baseUrl, String clientId, String clientSecret, String senderId, String countryCode) {
        requireValue(clientId, "Hubtel client ID");
        requireValue(clientSecret, "Hubtel client secret");
        RestClient client = RestClient.create();
        return (phone, message) -> {
            String uri = UriComponentsBuilder.fromHttpUrl(baseUrl)
                    .queryParam("clientid", clientId)
                    .queryParam("clientsecret", clientSecret)
                    .queryParam("from", senderId)
                    .queryParam("to", PhoneNumbers.toInternational(phone, countryCode))
                    .queryParam("content", message)
                    .encode()
                    .toUriString();
            client.get().uri(uri).retrieve().toBodilessEntity();
        };
    }

    /** Arkesel SMS v2 API. */
    public static SmsGateway arkesel(String baseUrl, String apiKey, String senderId, String countryCode) {
        requireValue(apiKey, "Arkesel API key");
        RestClient client = RestClient.builder()
                .defaultHeader("api-key", apiKey)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
        return (phone, message) -> client.post()
                .uri(baseUrl)
                .body(Map.of(
                        "sender", senderId,
                        "message", message,
                        "recipients", List.of(PhoneNumbers.toInternational(phone, countryCode))
                ))
                .retrieve()
                .toBodilessEntity();
    }

    private static void requireValue(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(what + " is required for the SMS provider chosen in Settings > Notifications");
        }
    }
}
