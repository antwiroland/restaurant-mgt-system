package com.restaurantmanager.core.store.common;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "store_settings")
public class StoreSettingsEntity {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    /** On: a submitted requisition waits for a department manager's endorsement before store approval. */
    @Column(name = "require_department_endorsement", nullable = false)
    private boolean requireDepartmentEndorsement;

    /** Off: whoever raised a requisition (or write-off) may not approve it. */
    @Column(name = "allow_self_approval", nullable = false)
    private boolean allowSelfApproval;

    @Column(name = "default_return_days", nullable = false)
    private int defaultReturnDays = 7;

    @Column(name = "expiry_warning_days", nullable = false)
    private int expiryWarningDays = 30;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public Integer getId() { return id; }
    public boolean isRequireDepartmentEndorsement() { return requireDepartmentEndorsement; }
    public void setRequireDepartmentEndorsement(boolean value) { this.requireDepartmentEndorsement = value; }
    public boolean isAllowSelfApproval() { return allowSelfApproval; }
    public void setAllowSelfApproval(boolean allowSelfApproval) { this.allowSelfApproval = allowSelfApproval; }
    public int getDefaultReturnDays() { return defaultReturnDays; }
    public void setDefaultReturnDays(int defaultReturnDays) { this.defaultReturnDays = defaultReturnDays; }
    public int getExpiryWarningDays() { return expiryWarningDays; }
    public void setExpiryWarningDays(int expiryWarningDays) { this.expiryWarningDays = expiryWarningDays; }
    public UUID getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(UUID updatedBy) { this.updatedBy = updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
