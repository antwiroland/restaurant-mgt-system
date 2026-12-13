package com.restaurantmanager.core.hr.payroll.disbursement;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One provider call or callback for a payment (no account numbers). */
@Entity
@Table(name = "hr_payout_events")
public class PayoutEventEntity {
    @Id private UUID id;
    @Column(name = "item_id", nullable = false) private UUID itemId;
    @Column(nullable = false, length = 60) private String reference;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PayoutEventAction action;
    @Column(nullable = false, length = 20) private String outcome;
    @Column(name = "provider_status", length = 30) private String providerStatus;
    @Column(length = 500) private String message;
    @Column(name = "provider_event_id", length = 80) private String providerEventId;
    @Column(name = "actor_id") private UUID actorId;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = Instant.now(); }

    public static PayoutEventEntity of(PayoutItemEntity item, PayoutEventAction action, String outcome, String providerStatus,
                                       String message, UUID actorId) {
        PayoutEventEntity e = new PayoutEventEntity();
        e.itemId = item.getId();
        e.reference = item.getReference();
        e.action = action;
        e.outcome = outcome;
        e.providerStatus = providerStatus;
        e.message = message == null ? null : message.length() > 500 ? message.substring(0, 500) : message;
        e.actorId = actorId;
        return e;
    }

    public UUID getId() { return id; }
    public UUID getItemId() { return itemId; }
    public String getReference() { return reference; }
    public PayoutEventAction getAction() { return action; }
    public String getOutcome() { return outcome; }
    public String getProviderStatus() { return providerStatus; }
    public String getMessage() { return message; }
    public String getProviderEventId() { return providerEventId; }
    public void setProviderEventId(String providerEventId) { this.providerEventId = providerEventId; }
    public UUID getActorId() { return actorId; }
    public Instant getCreatedAt() { return createdAt; }
}
