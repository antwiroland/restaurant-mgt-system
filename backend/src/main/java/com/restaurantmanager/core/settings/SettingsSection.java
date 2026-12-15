package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.ApiException;

import java.util.Locale;

/** The sections of Settings in the admin dashboard. */
public enum SettingsSection {
    GENERAL("General", false),
    MAIL("Mail", true),
    PAYMENTS("Payments", true),
    ORDERS("Orders", false),
    TABLES("Tables", false),
    LOYALTY("Loyalty", false),
    HR("HR", false),
    INVENTORY("Inventory", false),
    STORE("Store", false),
    EMAIL("Email", false),
    NOTIFICATIONS("Notifications", true),
    PAYROLL("Payroll", true);

    private final String label;
    /** Holds credentials or moves money: changes need confirmation in the UI and are never granted to managers by default. */
    private final boolean sensitive;

    SettingsSection(String label, boolean sensitive) {
        this.label = label;
        this.sensitive = sensitive;
    }

    public String label() { return label; }
    public boolean sensitive() { return sensitive; }
    public String key() { return name().toLowerCase(Locale.ROOT); }
    public String viewPermission() { return "settings." + key() + ".view"; }
    public String managePermission() { return "settings." + key() + ".manage"; }

    public static SettingsSection parse(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ApiException(404, "Unknown settings section");
        }
    }
}
