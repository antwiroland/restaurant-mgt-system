package com.restaurantmanager.core.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.common.ApiException;

import java.nio.charset.StandardCharsets;

/** Checks client-supplied JSON that is stored as-is (carts, POS drafts): an object, of bounded size. */
public final class StoredJson {
    private StoredJson() {
    }

    public static String object(ObjectMapper mapper, JsonNode payload, int maxBytes) {
        if (payload == null || !payload.isObject()) {
            throw new ApiException(400, "payload must be a JSON object");
        }
        try {
            String json = mapper.writeValueAsString(payload);
            if (json.getBytes(StandardCharsets.UTF_8).length > maxBytes) {
                throw new ApiException(413, "This is too large to save");
            }
            return json;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new ApiException(400, "payload is not valid JSON");
        }
    }

    public static JsonNode read(ObjectMapper mapper, String json) {
        try {
            return mapper.readTree(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return mapper.createObjectNode();
        }
    }
}
