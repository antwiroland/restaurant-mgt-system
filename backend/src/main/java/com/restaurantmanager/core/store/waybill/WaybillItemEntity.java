package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.store.catalog.IssueClassification;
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
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A waybill line: a frozen copy of what was issued (code, name, unit and classification as they were then). */
@Entity
@Immutable
@Table(name = "store_waybill_items")
public class WaybillItemEntity {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "waybill_id", nullable = false)
    private WaybillEntity waybill;

    @Column(name = "requisition_item_id", nullable = false)
    private UUID requisitionItemId;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "item_code", nullable = false, length = 40)
    private String itemCode;

    @Column(name = "item_name", nullable = false, length = 160)
    private String itemName;

    @Column(name = "category_name", length = 80)
    private String categoryName;

    @Column(name = "unit_code", nullable = false, length = 12)
    private String unitCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IssueClassification classification;

    @Column(name = "qty_requested", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyRequested;

    @Column(name = "qty_approved", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyApproved;

    @Column(name = "qty_issued", nullable = false, precision = 14, scale = 3)
    private BigDecimal qtyIssued;

    @Column(name = "unit_cost", precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Column(name = "expected_return_date")
    private LocalDate expectedReturnDate;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    public UUID getId() { return id; }
    public WaybillEntity getWaybill() { return waybill; }
    void setWaybill(WaybillEntity waybill) { this.waybill = waybill; }
    public UUID getRequisitionItemId() { return requisitionItemId; }
    public void setRequisitionItemId(UUID requisitionItemId) { this.requisitionItemId = requisitionItemId; }
    public int getLineNo() { return lineNo; }
    public void setLineNo(int lineNo) { this.lineNo = lineNo; }
    public UUID getItemId() { return itemId; }
    public void setItemId(UUID itemId) { this.itemId = itemId; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public String getUnitCode() { return unitCode; }
    public void setUnitCode(String unitCode) { this.unitCode = unitCode; }
    public IssueClassification getClassification() { return classification; }
    public void setClassification(IssueClassification classification) { this.classification = classification; }
    public BigDecimal getQtyRequested() { return qtyRequested; }
    public void setQtyRequested(BigDecimal qtyRequested) { this.qtyRequested = qtyRequested; }
    public BigDecimal getQtyApproved() { return qtyApproved; }
    public void setQtyApproved(BigDecimal qtyApproved) { this.qtyApproved = qtyApproved; }
    public BigDecimal getQtyIssued() { return qtyIssued; }
    public void setQtyIssued(BigDecimal qtyIssued) { this.qtyIssued = qtyIssued; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public LocalDate getExpectedReturnDate() { return expectedReturnDate; }
    public void setExpectedReturnDate(LocalDate expectedReturnDate) { this.expectedReturnDate = expectedReturnDate; }
}
