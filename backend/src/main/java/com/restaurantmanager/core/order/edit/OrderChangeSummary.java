package com.restaurantmanager.core.order.edit;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What an edit changed, in kitchen words ("+1 Juice", "Kelewele 2→1", "removed Jollof", "Waakye: note changed"),
 * worked out from the before/after snapshots of {@code order_modifications}. Lines are matched by their item id.
 */
public final class OrderChangeSummary {
    private OrderChangeSummary() {
    }

    public static List<String> describe(JsonNode before, JsonNode after) {
        Map<String, JsonNode> old = byItemId(before);
        Map<String, JsonNode> now = byItemId(after);
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, JsonNode> entry : now.entrySet()) {
            JsonNode line = entry.getValue();
            JsonNode was = old.get(entry.getKey());
            String name = label(line);
            int quantity = line.path("quantity").asInt();
            if (was == null) {
                parts.add("+" + quantity + " " + name);
                continue;
            }
            int previous = was.path("quantity").asInt();
            if (previous != quantity) {
                parts.add(name + " " + previous + "→" + quantity);
            }
            if (!Objects.equals(text(was.get("notes")), text(line.get("notes")))) {
                String note = text(line.get("notes"));
                parts.add(name + (note == null ? ": note removed" : ": note \"" + note + "\""));
            }
        }
        for (Map.Entry<String, JsonNode> entry : old.entrySet()) {
            if (!now.containsKey(entry.getKey())) {
                parts.add("removed " + label(entry.getValue()));
            }
        }
        String promoBefore = text(before == null ? null : before.get("promoCode"));
        String promoAfter = text(after == null ? null : after.get("promoCode"));
        if (promoBefore != null && promoAfter == null) {
            parts.add("promo " + promoBefore + " removed");
        }
        return parts;
    }

    public static String text(List<String> parts) {
        return parts.isEmpty() ? "No item changes" : String.join(" · ", parts);
    }

    private static Map<String, JsonNode> byItemId(JsonNode snapshot) {
        Map<String, JsonNode> lines = new LinkedHashMap<>();
        if (snapshot == null) {
            return lines;
        }
        int index = 0;
        for (JsonNode line : snapshot.path("items")) {
            String id = text(line.get("itemId"));
            lines.put(id == null ? "new-" + index : id, line);
            index++;
        }
        return lines;
    }

    private static String label(JsonNode line) {
        String name = line.path("name").asText("item");
        List<String> options = new ArrayList<>();
        line.path("options").forEach(option -> options.add(option.asText()));
        return options.isEmpty() ? name : name + " (" + String.join(", ", options) + ")";
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText();
        return value.isBlank() ? null : value;
    }
}
