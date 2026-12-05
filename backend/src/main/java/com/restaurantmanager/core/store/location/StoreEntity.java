package com.restaurantmanager.core.store.location;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "stores")
public class StoreEntity {
    @Id
    private UUID id;

    @Column(nullable = false, length = 20)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    /** Null only for a restaurant without branches. */
    @Column(name = "branch_id")
    private UUID branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "store_type", nullable = false, length = 20)
    private StoreType storeType = StoreType.CENTRAL;

    @Column(name = "parent_store_id")
    private UUID parentStoreId;

    @Column(length = 500)
    private String description;

    @Column(name = "manager_user_id")
    private UUID managerUserId;

    @Column(name = "keeper_user_id")
    private UUID keeperUserId;

    @Column(name = "storage_location", length = 160)
    private String storageLocation;

    @Column(nullable = false)
    private boolean active = true;

    /** Departments this store serves; empty = every department of its branch. */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "store_departments", joinColumns = @JoinColumn(name = "store_id"))
    @Column(name = "department_id")
    private Set<UUID> departmentIds = new HashSet<>();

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

    /** Whether staff of {@code departmentId} may requisition from this store. */
    public boolean serves(UUID departmentId) {
        return departmentIds.isEmpty() || departmentIds.contains(departmentId);
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public StoreType getStoreType() { return storeType; }
    public void setStoreType(StoreType storeType) { this.storeType = storeType; }
    public UUID getParentStoreId() { return parentStoreId; }
    public void setParentStoreId(UUID parentStoreId) { this.parentStoreId = parentStoreId; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public UUID getManagerUserId() { return managerUserId; }
    public void setManagerUserId(UUID managerUserId) { this.managerUserId = managerUserId; }
    public UUID getKeeperUserId() { return keeperUserId; }
    public void setKeeperUserId(UUID keeperUserId) { this.keeperUserId = keeperUserId; }
    public String getStorageLocation() { return storageLocation; }
    public void setStorageLocation(String storageLocation) { this.storageLocation = storageLocation; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Set<UUID> getDepartmentIds() { return departmentIds; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
}
