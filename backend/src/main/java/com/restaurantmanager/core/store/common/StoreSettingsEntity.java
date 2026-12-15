package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.settings.SettingsRow;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;


@Entity
@Table(name = "store_settings")
public class StoreSettingsEntity extends SettingsRow {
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

    /** Who decides on a requisition. Stored on each requisition when it is submitted. */
    @Enumerated(EnumType.STRING)
    @Column(name = "requisition_approval_mode", nullable = false, length = 20)
    private ApprovalMode requisitionApprovalMode = ApprovalMode.MANAGER;

    /** On: each waybill needs its signed paper copy uploaded and accepted (or a documented exception) before it is complete. */
    @Column(name = "require_signed_waybill", nullable = false)
    private boolean requireSignedWaybill = true;

    public Integer getId() { return id; }
    public boolean isRequireDepartmentEndorsement() { return requireDepartmentEndorsement; }
    public void setRequireDepartmentEndorsement(boolean value) { this.requireDepartmentEndorsement = value; }
    public boolean isAllowSelfApproval() { return allowSelfApproval; }
    public void setAllowSelfApproval(boolean allowSelfApproval) { this.allowSelfApproval = allowSelfApproval; }
    public int getDefaultReturnDays() { return defaultReturnDays; }
    public void setDefaultReturnDays(int defaultReturnDays) { this.defaultReturnDays = defaultReturnDays; }
    public int getExpiryWarningDays() { return expiryWarningDays; }
    public void setExpiryWarningDays(int expiryWarningDays) { this.expiryWarningDays = expiryWarningDays; }
    public ApprovalMode getRequisitionApprovalMode() { return requisitionApprovalMode; }
    public void setRequisitionApprovalMode(ApprovalMode mode) { this.requisitionApprovalMode = mode; }
    public boolean isRequireSignedWaybill() { return requireSignedWaybill; }
    public void setRequireSignedWaybill(boolean requireSignedWaybill) { this.requireSignedWaybill = requireSignedWaybill; }
}
