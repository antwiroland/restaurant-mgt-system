package com.restaurantmanager.core.settings;

/** What a push or in-app notification is about; each can be switched off in Settings > Notifications. */
public enum NotificationCategory {
    ORDERS,
    RESERVATIONS,
    PAYMENTS,
    INVENTORY,
    HR,
    PAYROLL,
    /** Not switchable (account security, direct replies). */
    ALWAYS
}
