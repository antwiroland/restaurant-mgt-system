package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.table.RestaurantTableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "reservations")
public class ReservationEntity {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "table_id", nullable = false)
    private RestaurantTableEntity table;

    @Column(name = "customer_name", nullable = false, length = 120)
    private String customerName;

    @Column(name = "customer_phone", nullable = false, length = 20)
    private String customerPhone;

    @Column(name = "customer_user_id")
    private UUID customerUserId;

    @Column(name = "party_size", nullable = false)
    private int partySize;

    @Column(name = "reserved_at", nullable = false)
    private Instant reservedAt;

    @Column(name = "duration_mins", nullable = false)
    private int durationMins;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(length = 1000)
    private String notes;

    /** Short, non-secret label customers quote to staff, e.g. "R-7KQ4M2". */
    @Column(nullable = false, unique = true, length = 12)
    private String reference;

    /** Keyed HMAC of the management code; the code itself is never stored in clear. */
    @Column(name = "manage_code_hash", length = 64)
    private String manageCodeHash;

    /** AES-GCM sealed copy of the code so the signed-in owner can see it again. */
    @Column(name = "manage_code_sealed", length = 200)
    private String manageCodeSealed;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    /** CUSTOMER_CODE, CUSTOMER_ACCOUNT or STAFF. */
    @Column(name = "cancelled_via", length = 20)
    private String cancelledVia;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** When this reservation put its table on RESERVED; cleared once the hold is handed back or the party is seated. */
    @Column(name = "table_held_at")
    private Instant tableHeldAt;

    /** When the party arrived and ordered at the held table. A seated reservation never holds the table again. */
    @Column(name = "seated_at")
    private Instant seatedAt;

    /** Deposit this booking needs (0 = none). */
    @Column(name = "deposit_required", nullable = false, precision = 12, scale = 2)
    private java.math.BigDecimal depositRequired = java.math.BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "deposit_status", nullable = false, length = 20)
    private com.restaurantmanager.core.reservation.deposit.DepositStatus depositStatus =
            com.restaurantmanager.core.reservation.deposit.DepositStatus.NONE;

    /** An unpaid PENDING_PAYMENT booking is released after this. */
    @Column(name = "payment_due_by")
    private Instant paymentDueBy;

    @PrePersist
    public void prePersist() {
        Instant now = Instant.now();
        if (id == null) {
            id = UUID.randomUUID();
        }
        createdAt = now;
        updatedAt = now;
        if (status == null) {
            status = ReservationStatus.PENDING;
        }
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public RestaurantTableEntity getTable() {
        return table;
    }

    public void setTable(RestaurantTableEntity table) {
        this.table = table;
    }

    public String getCustomerName() {
        return customerName;
    }

    public void setCustomerName(String customerName) {
        this.customerName = customerName;
    }

    public String getCustomerPhone() {
        return customerPhone;
    }

    public void setCustomerPhone(String customerPhone) {
        this.customerPhone = customerPhone;
    }

    public UUID getCustomerUserId() {
        return customerUserId;
    }

    public void setCustomerUserId(UUID customerUserId) {
        this.customerUserId = customerUserId;
    }

    public int getPartySize() {
        return partySize;
    }

    public void setPartySize(int partySize) {
        this.partySize = partySize;
    }

    public Instant getReservedAt() {
        return reservedAt;
    }

    public void setReservedAt(Instant reservedAt) {
        this.reservedAt = reservedAt;
    }

    public int getDurationMins() {
        return durationMins;
    }

    public void setDurationMins(int durationMins) {
        this.durationMins = durationMins;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public void setStatus(ReservationStatus status) {
        this.status = status;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getReference() {
        return reference;
    }

    public void setReference(String reference) {
        this.reference = reference;
    }

    public String getManageCodeHash() {
        return manageCodeHash;
    }

    public void setManageCodeHash(String manageCodeHash) {
        this.manageCodeHash = manageCodeHash;
    }

    public String getManageCodeSealed() {
        return manageCodeSealed;
    }

    public void setManageCodeSealed(String manageCodeSealed) {
        this.manageCodeSealed = manageCodeSealed;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public String getCancelledVia() {
        return cancelledVia;
    }

    public void setCancelledVia(String cancelledVia) {
        this.cancelledVia = cancelledVia;
    }

    public Instant getTableHeldAt() {
        return tableHeldAt;
    }

    public void setTableHeldAt(Instant tableHeldAt) {
        this.tableHeldAt = tableHeldAt;
    }

    public Instant getSeatedAt() {
        return seatedAt;
    }

    public void setSeatedAt(Instant seatedAt) {
        this.seatedAt = seatedAt;
    }

    public java.math.BigDecimal getDepositRequired() { return depositRequired; }
    public void setDepositRequired(java.math.BigDecimal depositRequired) { this.depositRequired = depositRequired; }
    public com.restaurantmanager.core.reservation.deposit.DepositStatus getDepositStatus() { return depositStatus; }
    public void setDepositStatus(com.restaurantmanager.core.reservation.deposit.DepositStatus depositStatus) { this.depositStatus = depositStatus; }
    public Instant getPaymentDueBy() { return paymentDueBy; }
    public void setPaymentDueBy(Instant paymentDueBy) { this.paymentDueBy = paymentDueBy; }
}
