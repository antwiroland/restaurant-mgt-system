package com.restaurantmanager.core.store.returns;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What a recipient owes the store for one returnable waybill line. Outstanding = issued - returned - written off; it is
 * only ever cleared by a recorded return or an approved write-off, never automatically.
 */
@Entity
@Table(name = "store_return_obligations")
public class ReturnObligationEntity {
    @Id
    private UUID id;

    @Column(name = "waybill_item_id", nullable = false, unique = true)
    private UUID waybillItemId;

    @Column(name = "waybill_id", nullable = false)
    private UUID waybillId;

    @Column(name = "requisition_id", nullable = false)
    private UUID requisitionId;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "recipient_user_id", nullable = false)
    private UUID recipientUserId;

    @Column(name = "qty_issued", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyIssued;

    @Column(name = "qty_returned", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyReturned = BigDecimal.ZERO;

    @Column(name = "qty_written_off", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyWrittenOff = BigDecimal.ZERO;

    @Column(name = "qty_outstanding", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyOutstanding;

    @Column(name = "expected_return_date", nullable = false)
    private LocalDate expectedReturnDate;

    @Column(name = "last_returned_at")
    private Instant lastReturnedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ObligationStatus status = ObligationStatus.OUTSTANDING;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    /** Recomputes outstanding and status from the issued, returned and written-off quantities. */
    public void recompute() {
        if (status == ObligationStatus.CANCELLED) {
            return;
        }
        qtyOutstanding = qtyIssued.subtract(qtyReturned).subtract(qtyWrittenOff);
        if (qtyOutstanding.signum() < 0) {
            throw new IllegalStateException("Outstanding quantity below zero");
        }
        if (qtyOutstanding.signum() > 0) {
            status = qtyReturned.signum() > 0 || qtyWrittenOff.signum() > 0 ? ObligationStatus.PARTIALLY_RETURNED : ObligationStatus.OUTSTANDING;
        } else {
            status = qtyWrittenOff.signum() > 0 ? ObligationStatus.CLOSED_WITH_WRITE_OFF : ObligationStatus.FULLY_RETURNED;
        }
    }

    public boolean open() {
        return status == ObligationStatus.OUTSTANDING || status == ObligationStatus.PARTIALLY_RETURNED;
    }

    public boolean overdue(LocalDate today) {
        return open() && expectedReturnDate.isBefore(today);
    }

    public UUID getId() { return id; }
    public UUID getWaybillItemId() { return waybillItemId; }
    public void setWaybillItemId(UUID waybillItemId) { this.waybillItemId = waybillItemId; }
    public UUID getWaybillId() { return waybillId; }
    public void setWaybillId(UUID waybillId) { this.waybillId = waybillId; }
    public UUID getRequisitionId() { return requisitionId; }
    public void setRequisitionId(UUID requisitionId) { this.requisitionId = requisitionId; }
    public UUID getItemId() { return itemId; }
    public void setItemId(UUID itemId) { this.itemId = itemId; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getDepartmentId() { return departmentId; }
    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }
    public UUID getRecipientUserId() { return recipientUserId; }
    public void setRecipientUserId(UUID recipientUserId) { this.recipientUserId = recipientUserId; }
    public BigDecimal getQtyIssued() { return qtyIssued; }
    public void setQtyIssued(BigDecimal qtyIssued) { this.qtyIssued = qtyIssued; }
    public BigDecimal getQtyReturned() { return qtyReturned; }
    public void setQtyReturned(BigDecimal qtyReturned) { this.qtyReturned = qtyReturned; }
    public BigDecimal getQtyWrittenOff() { return qtyWrittenOff; }
    public void setQtyWrittenOff(BigDecimal qtyWrittenOff) { this.qtyWrittenOff = qtyWrittenOff; }
    public BigDecimal getQtyOutstanding() { return qtyOutstanding; }
    public void setQtyOutstanding(BigDecimal qtyOutstanding) { this.qtyOutstanding = qtyOutstanding; }
    public LocalDate getExpectedReturnDate() { return expectedReturnDate; }
    public void setExpectedReturnDate(LocalDate expectedReturnDate) { this.expectedReturnDate = expectedReturnDate; }
    public Instant getLastReturnedAt() { return lastReturnedAt; }
    public void setLastReturnedAt(Instant lastReturnedAt) { this.lastReturnedAt = lastReturnedAt; }
    public ObligationStatus getStatus() { return status; }
    public void setStatus(ObligationStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
