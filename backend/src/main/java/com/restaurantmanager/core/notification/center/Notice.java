package com.restaurantmanager.core.notification.center;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A notification to publish through {@link NotificationCenter}. Build it with {@link #of(NotificationType, String)},
 * where the event key names the business event (for example {@code "requisition:<id>:approved"}): publishing the same
 * key twice never notifies the same person twice.
 *
 * <p>Messages must not carry sensitive figures (salary amounts, bank details): link to the record instead.
 */
public final class Notice {
    private final NotificationType type;
    private final String eventKey;
    private final Set<UUID> recipients = new LinkedHashSet<>();
    private String title;
    private String message;
    private String actionLabel;
    private String actionUrl;
    private String relatedType;
    private UUID relatedId;
    private NotificationPriority priority;
    private Instant expiresAt;
    private UUID actor;

    private Notice(NotificationType type, String eventKey) {
        this.type = Objects.requireNonNull(type);
        if (eventKey == null || eventKey.isBlank()) throw new IllegalArgumentException("eventKey is required");
        this.eventKey = eventKey.length() > 200 ? eventKey.substring(0, 200) : eventKey;
    }

    public static Notice of(NotificationType type, String eventKey) {
        return new Notice(type, eventKey);
    }

    /** Adds recipients (user ids); nulls are ignored, duplicates collapse to one notification. */
    public Notice to(Collection<UUID> userIds) {
        if (userIds != null) userIds.stream().filter(Objects::nonNull).forEach(recipients::add);
        return this;
    }

    public Notice to(UUID... userIds) {
        for (UUID id : userIds) if (id != null) recipients.add(id);
        return this;
    }

    /** The person whose action caused the event: never notified about their own action. */
    public Notice actor(UUID actor) {
        this.actor = actor;
        return this;
    }

    public Notice title(String title) {
        this.title = title;
        return this;
    }

    public Notice message(String message) {
        this.message = message;
        return this;
    }

    /** The page to open; {@code label} null keeps the type's default button text. */
    public Notice action(String label, String url) {
        this.actionLabel = label;
        this.actionUrl = url;
        return this;
    }

    public Notice action(String url) {
        return action(null, url);
    }

    public Notice related(String type, UUID id) {
        this.relatedType = type;
        this.relatedId = id;
        return this;
    }

    public Notice priority(NotificationPriority priority) {
        this.priority = priority;
        return this;
    }

    public Notice expiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
        return this;
    }

    public NotificationType type() { return type; }
    public String eventKey() { return eventKey; }
    public Set<UUID> recipients() {
        Set<UUID> out = new LinkedHashSet<>(recipients);
        if (actor != null) out.remove(actor);
        return out;
    }
    public String title() { return title; }
    public String message() { return message; }
    public String actionLabel() { return actionLabel != null ? actionLabel : type.actionLabel(); }
    public String actionUrl() { return actionUrl; }
    public String relatedType() { return relatedType; }
    public UUID relatedId() { return relatedId; }
    public NotificationPriority priority() { return priority != null ? priority : type.priority(); }
    public Instant expiresAt() { return expiresAt; }
}
