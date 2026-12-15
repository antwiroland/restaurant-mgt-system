package com.restaurantmanager.core.store.waybill;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A stock issue waybill: the business document for one confirmed issue against a requisition. Names and staff numbers
 * are copied at issue time so the document reads the same forever.
 */
@Entity
@Table(name = "store_waybills")
public class WaybillEntity {
    @Id
    private UUID id;

    @Column(name = "waybill_no", nullable = false, unique = true, length = 30)
    private String waybillNo;

    @Column(name = "requisition_id", nullable = false)
    private UUID requisitionId;

    @Column(name = "branch_id")
    private UUID branchId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "department_id", nullable = false)
    private UUID departmentId;

    @Column(name = "issued_by", nullable = false)
    private UUID issuedBy;

    @Column(name = "issued_by_name", nullable = false, length = 160)
    private String issuedByName;

    @Column(name = "issued_by_staff_no", length = 30)
    private String issuedByStaffNo;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "recipient_user_id", nullable = false)
    private UUID recipientUserId;

    @Column(name = "recipient_name", nullable = false, length = 160)
    private String recipientName;

    @Column(name = "recipient_staff_no", length = 30)
    private String recipientStaffNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private WaybillStatus status = WaybillStatus.PENDING_ACKNOWLEDGEMENT;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "acknowledgement_method", length = 20)
    private AcknowledgementMethod acknowledgementMethod;

    /** SHA-256 of the document's content at signing: proves later that the signed waybill was not altered. */
    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "reversed_by")
    private UUID reversedBy;

    @Column(name = "reversed_at")
    private Instant reversedAt;

    @Column(name = "reversal_reason", length = 500)
    private String reversalReason;

    @Column(name = "print_count", nullable = false)
    private int printCount;

    @Column(name = "last_printed_at")
    private Instant lastPrintedAt;

    @Column(length = 1000)
    private String notes;

    /** The client's key for the issue request: retrying the same submit returns this waybill instead of issuing twice. */
    @Column(name = "request_key", nullable = false, unique = true, length = 80)
    private String requestKey;

    @OneToMany(mappedBy = "waybill", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("lineNo ASC")
    private List<WaybillItemEntity> items = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "document_status", nullable = false, length = 30)
    private WaybillDocumentStatus documentStatus = WaybillDocumentStatus.NOT_REQUIRED;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "completed_at")
    private Instant completedAt;

    /** Set when completed without an accepted signed copy: the documented reason. */
    @Column(name = "completion_exception", length = 500)
    private String completionException;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        createdAt = Instant.now();
    }

    public void addItem(WaybillItemEntity item) {
        item.setWaybill(this);
        items.add(item);
    }

    public UUID getId() { return id; }
    public String getWaybillNo() { return waybillNo; }
    public void setWaybillNo(String waybillNo) { this.waybillNo = waybillNo; }
    public UUID getRequisitionId() { return requisitionId; }
    public void setRequisitionId(UUID requisitionId) { this.requisitionId = requisitionId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getDepartmentId() { return departmentId; }
    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }
    public UUID getIssuedBy() { return issuedBy; }
    public void setIssuedBy(UUID issuedBy) { this.issuedBy = issuedBy; }
    public String getIssuedByName() { return issuedByName; }
    public void setIssuedByName(String issuedByName) { this.issuedByName = issuedByName; }
    public String getIssuedByStaffNo() { return issuedByStaffNo; }
    public void setIssuedByStaffNo(String issuedByStaffNo) { this.issuedByStaffNo = issuedByStaffNo; }
    public Instant getIssuedAt() { return issuedAt; }
    public void setIssuedAt(Instant issuedAt) { this.issuedAt = issuedAt; }
    public UUID getRecipientUserId() { return recipientUserId; }
    public void setRecipientUserId(UUID recipientUserId) { this.recipientUserId = recipientUserId; }
    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }
    public String getRecipientStaffNo() { return recipientStaffNo; }
    public void setRecipientStaffNo(String recipientStaffNo) { this.recipientStaffNo = recipientStaffNo; }
    public WaybillStatus getStatus() { return status; }
    public void setStatus(WaybillStatus status) { this.status = status; }
    public Instant getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(Instant acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }
    public AcknowledgementMethod getAcknowledgementMethod() { return acknowledgementMethod; }
    public void setAcknowledgementMethod(AcknowledgementMethod acknowledgementMethod) { this.acknowledgementMethod = acknowledgementMethod; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public UUID getReversedBy() { return reversedBy; }
    public void setReversedBy(UUID reversedBy) { this.reversedBy = reversedBy; }
    public Instant getReversedAt() { return reversedAt; }
    public void setReversedAt(Instant reversedAt) { this.reversedAt = reversedAt; }
    public String getReversalReason() { return reversalReason; }
    public void setReversalReason(String reversalReason) { this.reversalReason = reversalReason; }
    public int getPrintCount() { return printCount; }
    public void setPrintCount(int printCount) { this.printCount = printCount; }
    public Instant getLastPrintedAt() { return lastPrintedAt; }
    public void setLastPrintedAt(Instant lastPrintedAt) { this.lastPrintedAt = lastPrintedAt; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public String getRequestKey() { return requestKey; }
    public void setRequestKey(String requestKey) { this.requestKey = requestKey; }
    public List<WaybillItemEntity> getItems() { return items; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public WaybillDocumentStatus getDocumentStatus() { return documentStatus; }
    public void setDocumentStatus(WaybillDocumentStatus documentStatus) { this.documentStatus = documentStatus; }
    public UUID getCompletedBy() { return completedBy; }
    public void setCompletedBy(UUID completedBy) { this.completedBy = completedBy; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public String getCompletionException() { return completionException; }
    public void setCompletionException(String completionException) { this.completionException = completionException; }

    /** Settled on paper: completed, or (when no copy was required) digitally signed by the recipient. */
    public boolean documented() {
        return status != WaybillStatus.REVERSED && (documentStatus == WaybillDocumentStatus.COMPLETED
                || (documentStatus == WaybillDocumentStatus.NOT_REQUIRED && status == WaybillStatus.ACKNOWLEDGED));
    }
}
