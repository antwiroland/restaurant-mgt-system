package com.restaurantmanager.core.reservation.deposit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A reservation deposit taken off a bill. Unique per reservation: a deposit is used once. */
@Entity
@Table(name = "reservation_deposit_applications")
public class DepositApplicationEntity {
    @Id
    private UUID id;

    @Column(name = "reservation_id", nullable = false, unique = true)
    private UUID reservationId;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    /** The RESERVATION_DEPOSIT payment on the order. */
    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "applied_by")
    private UUID appliedBy;

    @Column(name = "applied_at", nullable = false)
    private Instant appliedAt;

    protected DepositApplicationEntity() {
    }

    public DepositApplicationEntity(UUID reservationId, UUID orderId, UUID paymentId, BigDecimal amount, UUID appliedBy) {
        this.reservationId = reservationId;
        this.orderId = orderId;
        this.paymentId = paymentId;
        this.amount = amount;
        this.appliedBy = appliedBy;
    }

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (appliedAt == null) {
            appliedAt = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public UUID getReservationId() { return reservationId; }
    public UUID getOrderId() { return orderId; }
    public UUID getPaymentId() { return paymentId; }
    public BigDecimal getAmount() { return amount; }
    public UUID getAppliedBy() { return appliedBy; }
    public Instant getAppliedAt() { return appliedAt; }
}
