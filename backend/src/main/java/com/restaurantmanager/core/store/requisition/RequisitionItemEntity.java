package com.restaurantmanager.core.store.requisition;

import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One item on a requisition, in base units. Its classification is a snapshot taken when the line is written: changing
 * the item's default later never rewrites this line, its waybills or its return obligations.
 */
@Entity
@Table(name = "store_requisition_items")
public class RequisitionItemEntity {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requisition_id", nullable = false)
    private RequisitionEntity requisition;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    private StoreItemEntity item;

    @Column(name = "requested_qty", nullable = false, precision = 14, scale = 3)
    private BigDecimal requestedQty;

    @Column(name = "approved_qty", precision = 14, scale = 3)
    private BigDecimal approvedQty;

    @Column(name = "issued_qty", nullable = false, precision = 14, scale = 3)
    private BigDecimal issuedQty = BigDecimal.ZERO;

    @Column(name = "cancelled_qty", nullable = false, precision = 14, scale = 3)
    private BigDecimal cancelledQty = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IssueClassification classification;

    @Column(name = "classification_overridden", nullable = false)
    private boolean classificationOverridden;

    @Column(name = "override_reason", length = 500)
    private String overrideReason;

    @Column(name = "expected_return_date")
    private LocalDate expectedReturnDate;

    @Column(length = 500)
    private String notes;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    /** Approved and neither issued nor cancelled yet. */
    public BigDecimal remaining() {
        if (approvedQty == null) {
            return BigDecimal.ZERO;
        }
        return approvedQty.subtract(issuedQty).subtract(cancelledQty);
    }

    public UUID getId() { return id; }
    public RequisitionEntity getRequisition() { return requisition; }
    void setRequisition(RequisitionEntity requisition) { this.requisition = requisition; }
    public int getLineNo() { return lineNo; }
    public void setLineNo(int lineNo) { this.lineNo = lineNo; }
    public StoreItemEntity getItem() { return item; }
    public void setItem(StoreItemEntity item) { this.item = item; }
    public BigDecimal getRequestedQty() { return requestedQty; }
    public void setRequestedQty(BigDecimal requestedQty) { this.requestedQty = requestedQty; }
    public BigDecimal getApprovedQty() { return approvedQty; }
    public void setApprovedQty(BigDecimal approvedQty) { this.approvedQty = approvedQty; }
    public BigDecimal getIssuedQty() { return issuedQty; }
    public void setIssuedQty(BigDecimal issuedQty) { this.issuedQty = issuedQty; }
    public BigDecimal getCancelledQty() { return cancelledQty; }
    public void setCancelledQty(BigDecimal cancelledQty) { this.cancelledQty = cancelledQty; }
    public IssueClassification getClassification() { return classification; }
    public void setClassification(IssueClassification classification) { this.classification = classification; }
    public boolean isClassificationOverridden() { return classificationOverridden; }
    public void setClassificationOverridden(boolean classificationOverridden) { this.classificationOverridden = classificationOverridden; }
    public String getOverrideReason() { return overrideReason; }
    public void setOverrideReason(String overrideReason) { this.overrideReason = overrideReason; }
    public LocalDate getExpectedReturnDate() { return expectedReturnDate; }
    public void setExpectedReturnDate(LocalDate expectedReturnDate) { this.expectedReturnDate = expectedReturnDate; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
