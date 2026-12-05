package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.common.ApiException;

/** Trimming and required-text checks for store requests. */
public final class Texts {
    private Texts() {
    }

    public static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public static String required(String value, String label) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            throw new ApiException(400, label + " is required");
        }
        return trimmed;
    }

    public static boolean containsIgnoreCase(String haystack, String needle) {
        return haystack != null && haystack.toLowerCase().contains(needle);
    }
}
