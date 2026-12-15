package com.restaurantmanager.core.settings;

import java.util.List;

/**
 * The emails the application sends that a restaurant can switch off and reword (Settings > Email). Password reset and
 * email verification are not here: they are account security emails and are always sent when mail is configured.
 * Placeholders are written {{name}}; only the ones listed for a template are allowed.
 */
public enum EmailTemplateType {
    RESERVATION_BOOKED("Reservation booked", "Customers",
            List.of("venue", "reference", "partySize", "when", "code", "manageUrl"),
            "Your reservation {{reference}}",
            "{{venue}}: table for {{partySize}} on {{when}} is booked (ref {{reference}}). Your reservation code is {{code}}. "
                    + "Use it to view or cancel at {{manageUrl}}. Keep it private."),
    RESERVATION_CONFIRMED("Reservation confirmed", "Customers",
            List.of("venue", "reference", "when", "table"),
            "Reservation {{reference}} confirmed",
            "{{venue}}: your reservation {{reference}} on {{when}} is confirmed (table {{table}})."),
    RESERVATION_CANCELLED("Reservation cancelled", "Customers",
            List.of("venue", "reference", "when"),
            "Reservation {{reference}} cancelled",
            "{{venue}}: reservation {{reference}} on {{when}} has been cancelled."),
    ORDER_CONFIRMATION("Order placed", "Customers",
            List.of("venue", "customerName", "orderNumber", "orderType", "total", "trackingUrl"),
            "Order {{orderNumber}} received",
            "Hi {{customerName}},\n\nThanks for your order {{orderNumber}} ({{orderType}}) at {{venue}}. Total: {{total}}.\n"
                    + "Follow it at {{trackingUrl}}.\n\n{{venue}}"),
    PAYMENT_RECEIPT("Payment received", "Customers",
            List.of("venue", "customerName", "orderNumber", "amount", "method", "reference"),
            "Payment received for order {{orderNumber}}",
            "Hi {{customerName}},\n\nWe received {{amount}} by {{method}} for order {{orderNumber}} (reference {{reference}}).\n\n{{venue}}"),
    REFUND_ISSUED("Refund issued", "Customers",
            List.of("venue", "customerName", "orderNumber", "amount", "reason"),
            "Refund for order {{orderNumber}}",
            "Hi {{customerName}},\n\nWe have refunded {{amount}} for order {{orderNumber}}. Reason: {{reason}}.\n"
                    + "Mobile Money and card refunds can take a few days to arrive.\n\n{{venue}}"),
    PAYSLIP_AVAILABLE("Payslip available", "Employees",
            List.of("venue", "employeeName", "period", "payDate"),
            "Your payslip for {{period}}",
            "Hi {{employeeName}},\n\nYour payslip for {{period}} (pay date {{payDate}}) is ready. Sign in and open My Payslips to view it.\n\n{{venue}}");

    private final String label;
    private final String audience;
    private final List<String> placeholders;
    private final String defaultSubject;
    private final String defaultBody;

    EmailTemplateType(String label, String audience, List<String> placeholders, String defaultSubject, String defaultBody) {
        this.label = label;
        this.audience = audience;
        this.placeholders = placeholders;
        this.defaultSubject = defaultSubject;
        this.defaultBody = defaultBody;
    }

    public String label() { return label; }
    public String audience() { return audience; }
    public List<String> placeholders() { return placeholders; }
    public String defaultSubject() { return defaultSubject; }
    public String defaultBody() { return defaultBody; }
}
