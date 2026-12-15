package com.restaurantmanager.core.notification.center;

/**
 * Push / live delivery of a stored notification. The in-app notification exists as soon as the business transaction
 * commits; this tracks only the extra channels. PENDING until the after-commit dispatch ran, SENT when it succeeded,
 * FAILED (retried with backoff) when the push provider failed, SKIPPED when push is switched off for the category.
 */
public enum DeliveryStatus {
    PENDING, SENT, FAILED, SKIPPED
}
