package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.notification.email.EmailGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends the emails listed in {@link EmailTemplateType} using the restaurant's wording (Settings > Email), only when
 * email notifications and that template are switched on. Delivery happens after the transaction commits and off the
 * request thread, so a slow or failing mail server never holds up an order or payment.
 */
@Service
public class TemplatedEmailService {
    private static final Logger log = LoggerFactory.getLogger(TemplatedEmailService.class);
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z]+)\\s*}}");

    private final SettingsService settings;
    private final EmailTemplateRepository templates;
    private final EmailGateway gateway;
    private final ExecutorService executor;

    public TemplatedEmailService(SettingsService settings, EmailTemplateRepository templates, EmailGateway gateway,
                                 ExecutorService notificationExecutor) {
        this.settings = settings;
        this.templates = templates;
        this.gateway = gateway;
        this.executor = notificationExecutor;
    }

    public record Rendered(String subject, String body) {
    }

    /** Sends to {@code to} (skipped when blank), plus a copy to the staff address for customer emails when one is set. */
    public void send(EmailTemplateType type, String to, Map<String, String> values) {
        if (!settings.email().enabled()) return;
        EmailTemplateEntity custom = templates.findById(type.name()).orElse(null);
        if (custom != null && !custom.isEnabled()) return;
        Rendered rendered = render(custom == null ? type.defaultSubject() : custom.getSubject(),
                custom == null ? type.defaultBody() : custom.getBody(), values);
        Map<String, Rendered> outgoing = new LinkedHashMap<>();
        if (to != null && !to.isBlank()) outgoing.put(to.trim(), rendered);
        // Reservation emails are copied to the staff address, without the guest's private reservation code.
        String copy = settings.email().staffCopyAddress();
        if (copy != null && type.name().startsWith("RESERVATION_") && !outgoing.containsKey(copy)) {
            Map<String, String> staffValues = new HashMap<>(values);
            if (staffValues.containsKey("code")) staffValues.put("code", "(sent to the guest only)");
            outgoing.put(copy, render(custom == null ? type.defaultSubject() : custom.getSubject(),
                    custom == null ? type.defaultBody() : custom.getBody(), staffValues));
        }
        if (outgoing.isEmpty()) return;
        Runnable delivery = () -> executor.execute(() -> outgoing.forEach((recipient, message) -> {
            try {
                gateway.send(recipient, message.subject(), message.body());
            } catch (RuntimeException ex) {
                log.warn("{} email could not be sent: {}", type, ex.getMessage());
            }
        }));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delivery.run();
                }
            });
        } else {
            delivery.run();
        }
    }

    public static Rendered render(String subject, String body, Map<String, String> values) {
        return new Rendered(fill(subject, values).replaceAll("[\\r\\n]+", " "), fill(body, values));
    }

    private static String fill(String text, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value == null ? "" : value));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Rejects placeholders the template does not offer, so a typo is caught when saving rather than sent to customers. */
    public static void validate(EmailTemplateType type, String subject, String body) {
        List<String> unknown = new java.util.ArrayList<>();
        for (String text : List.of(subject, body)) {
            Matcher m = PLACEHOLDER.matcher(text);
            while (m.find()) {
                if (!type.placeholders().contains(m.group(1)) && !unknown.contains(m.group(1))) unknown.add(m.group(1));
            }
        }
        if (!unknown.isEmpty()) {
            throw new ApiException(400, "Unknown placeholder" + (unknown.size() == 1 ? " " : "s ")
                    + String.join(", ", unknown.stream().map(u -> "{{" + u + "}}").toList())
                    + ". Available: " + String.join(", ", type.placeholders().stream().map(p -> "{{" + p + "}}").toList()));
        }
    }
}
