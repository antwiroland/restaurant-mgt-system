package com.restaurantmanager.core.store.receiving;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** One item on a goods received note: as entered (unit, quantity, price) and in base units. */
@Entity
@Table(name = "store_goods_receipt_items")
public class GoodsReceiptItemEntity {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "receipt_id", nullable = false)
    private GoodsReceiptEntity receipt;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "unit_id", nullable = false)
    private UUID unitId;

    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal quantity;

    @Column(name = "quantity_base", nullable = false, precision = 14, scale = 3)
    private BigDecimal quantityBase;

    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Column(name = "unit_cost_base", nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCostBase;

    @Column(name = "line_value", nullable = false, precision = 14, scale = 2)
    private BigDecimal lineValue;

    /** What the order said, when known; the difference from {@code quantityReceived} is missing (a partial delivery). */
    @Column(name = "quantity_ordered", precision = 14, scale = 3)
    private BigDecimal quantityOrdered;

    /** What physically arrived. {@code quantity} (accepted into stock) = received - damaged - rejected. */
    @Column(name = "quantity_received", precision = 14, scale = 3)
    private BigDecimal quantityReceived;

    @Column(name = "quantity_damaged", nullable = false, precision = 14, scale = 3)
    private BigDecimal quantityDamaged = BigDecimal.ZERO;

    @Column(name = "quantity_rejected", nullable = false, precision = 14, scale = 3)
    private BigDecimal quantityRejected = BigDecimal.ZERO;

    @Column(name = "batch_no", length = 60)
    private String batchNo;

    @Column(name = "expiry_date")
    private LocalDate expiryDate;

    @Column(length = 500)
    private String remarks;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
    }

    public UUID getId() { return id; }
    public GoodsReceiptEntity getReceipt() { return receipt; }
    void setReceipt(GoodsReceiptEntity receipt) { this.receipt = receipt; }
    public int getLineNo() { return lineNo; }
    public void setLineNo(int lineNo) { this.lineNo = lineNo; }
    public UUID getItemId() { return itemId; }
    public void setItemId(UUID itemId) { this.itemId = itemId; }
    public UUID getUnitId() { return unitId; }
    public void setUnitId(UUID unitId) { this.unitId = unitId; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getQuantityBase() { return quantityBase; }
    public void setQuantityBase(BigDecimal quantityBase) { this.quantityBase = quantityBase; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
    public BigDecimal getUnitCostBase() { return unitCostBase; }
    public void setUnitCostBase(BigDecimal unitCostBase) { this.unitCostBase = unitCostBase; }
    public BigDecimal getLineValue() { return lineValue; }
    public void setLineValue(BigDecimal lineValue) { this.lineValue = lineValue; }
    public BigDecimal getQuantityOrdered() { return quantityOrdered; }
    public void setQuantityOrdered(BigDecimal quantityOrdered) { this.quantityOrdered = quantityOrdered; }
    public BigDecimal getQuantityReceived() { return quantityReceived; }
    public void setQuantityReceived(BigDecimal quantityReceived) { this.quantityReceived = quantityReceived; }
    public BigDecimal getQuantityDamaged() { return quantityDamaged; }
    public void setQuantityDamaged(BigDecimal quantityDamaged) { this.quantityDamaged = quantityDamaged; }
    public BigDecimal getQuantityRejected() { return quantityRejected; }
    public void setQuantityRejected(BigDecimal quantityRejected) { this.quantityRejected = quantityRejected; }
    public String getBatchNo() { return batchNo; }
    public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }
    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
}
