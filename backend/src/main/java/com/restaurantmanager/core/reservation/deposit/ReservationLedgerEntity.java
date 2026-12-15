package com.restaurantmanager.core.reservation.deposit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One money movement on a reservation. Append-only: never updated or deleted. */
@Entity
@Table(name = "reservation_ledger")
public class ReservationLedgerEntity {
    public enum EntryType {
        /** Deposit money came in (online or cash). */
        DEPOSIT_RECEIVED,
        /** Held deposit taken off the guest's bill. */
        DEPOSIT_APPLIED,
        /** Held deposit given back. */
        DEPOSIT_REFUNDED,
        /** Held deposit kept as a cancellation or no-show fee. */
        FEE_RETAINED,
        /** Fee larger than the deposit: the difference is owed by the guest. */
        FEE_OUTSTANDING,
        /** Fee larger than the deposit: the difference is forgiven. */
        FEE_WAIVED
    }

    @Id
    private UUID id;

    @Column(name = "reservation_id", nullable = false)
    private UUID reservationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20)
    private EntryType entryType;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected ReservationLedgerEntity() {
    }

    public ReservationLedgerEntity(UUID reservationId, EntryType entryType, BigDecimal amount, UUID paymentId, UUID orderId,
                                   String note, UUID createdBy) {
        this.reservationId = reservationId;
        this.entryType = entryType;
        this.amount = amount;
        this.paymentId = paymentId;
        this.orderId = orderId;
        this.note = note;
        this.createdBy = createdBy;
    }

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public UUID getReservationId() { return reservationId; }
    public EntryType getEntryType() { return entryType; }
    public BigDecimal getAmount() { return amount; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getOrderId() { return orderId; }
    public String getNote() { return note; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
