package com.restaurantmanager.core.store.returns;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A report of missing, lost or damaged stock; it leaves the books only when a second person approves it. */
@Entity
@Table(name = "store_write_offs")
public class WriteOffEntity {
    @Id
    private UUID id;

    @Column(name = "write_off_no", nullable = false, unique = true, length = 30)
    private String writeOffNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WriteOffSource source;

    @Column(name = "obligation_id")
    private UUID obligationId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WriteOffKind kind;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(length = 1000)
    private String comments;

    @Column(name = "responsible_department_id")
    private UUID responsibleDepartmentId;

    @Column(name = "responsible_user_id")
    private UUID responsibleUserId;

    @Column(name = "unit_cost", precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WriteOffStatus status = WriteOffStatus.PENDING_APPROVAL;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_comment", length = 500)
    private String decisionComment;

    @Version
    private long version;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (requestedAt == null) {
            requestedAt = Instant.now();
        }
    }

    public UUID getId() { return id; }
    public String getWriteOffNo() { return writeOffNo; }
    public void setWriteOffNo(String writeOffNo) { this.writeOffNo = writeOffNo; }
    public WriteOffSource getSource() { return source; }
    public void setSource(WriteOffSource source) { this.source = source; }
    public UUID getObligationId() { return obligationId; }
    public void setObligationId(UUID obligationId) { this.obligationId = obligationId; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getItemId() { return itemId; }
    public void setItemId(UUID itemId) { this.itemId = itemId; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public WriteOffKind getKind() { return kind; }
    public void setKind(WriteOffKind kind) { this.kind = kind; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getComments() { return comments; }
    public void setComments(String comments) { this.comments = comments; }
    public UUID getResponsibleDepartmentId() { return responsibleDepartmentId; }
    public void setResponsibleDepartmentId(UUID responsibleDepartmentId) { this.responsibleDepartmentId = responsibleDepartmentId; }
    public UUID getResponsibleUserId() { return responsibleUserId; }
    public void setResponsibleUserId(UUID responsibleUserId) { this.responsibleUserId = responsibleUserId; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public WriteOffStatus getStatus() { return status; }
    public void setStatus(WriteOffStatus status) { this.status = status; }
    public UUID getRequestedBy() { return requestedBy; }
    public void setRequestedBy(UUID requestedBy) { this.requestedBy = requestedBy; }
    public Instant getRequestedAt() { return requestedAt; }
    public void setRequestedAt(Instant requestedAt) { this.requestedAt = requestedAt; }
    public long getVersion() { return version; }
    public UUID getDecidedBy() { return decidedBy; }
    public void setDecidedBy(UUID decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getDecisionComment() { return decisionComment; }
    public void setDecisionComment(String decisionComment) { this.decisionComment = decisionComment; }
}
