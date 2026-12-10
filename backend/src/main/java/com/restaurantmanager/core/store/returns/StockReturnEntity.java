package com.restaurantmanager.core.store.returns;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A return of returnable items to a store, received by a storekeeper. */
@Entity
@Table(name = "store_returns")
public class StockReturnEntity {
    @Id
    private UUID id;

    @Column(name = "return_no", nullable = false, unique = true, length = 30)
    private String returnNo;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "department_id")
    private UUID departmentId;

    @Column(name = "returned_by_user_id")
    private UUID returnedByUserId;

    @Column(name = "returned_by_name", nullable = false, length = 160)
    private String returnedByName;

    @Column(name = "received_by", nullable = false)
    private UUID receivedBy;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(length = 1000)
    private String notes;

    @Column(name = "request_key", nullable = false, unique = true, length = 80)
    private String requestKey;

    @OneToMany(mappedBy = "stockReturn", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<StockReturnItemEntity> items = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        createdAt = Instant.now();
    }

    public void addItem(StockReturnItemEntity item) {
        item.setStockReturn(this);
        items.add(item);
    }

    public UUID getId() { return id; }
    public String getReturnNo() { return returnNo; }
    public void setReturnNo(String returnNo) { this.returnNo = returnNo; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getDepartmentId() { return departmentId; }
    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }
    public UUID getReturnedByUserId() { return returnedByUserId; }
    public void setReturnedByUserId(UUID returnedByUserId) { this.returnedByUserId = returnedByUserId; }
    public String getReturnedByName() { return returnedByName; }
    public void setReturnedByName(String returnedByName) { this.returnedByName = returnedByName; }
    public UUID getReceivedBy() { return receivedBy; }
    public void setReceivedBy(UUID receivedBy) { this.receivedBy = receivedBy; }
    public Instant getReceivedAt() { return receivedAt; }
    public void setReceivedAt(Instant receivedAt) { this.receivedAt = receivedAt; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getRequestKey() { return requestKey; }
    public void setRequestKey(String requestKey) { this.requestKey = requestKey; }
    public List<StockReturnItemEntity> getItems() { return items; }
    public Instant getCreatedAt() { return createdAt; }
}
