package com.restaurantmanager.core.hr.payroll.disbursement;

import com.restaurantmanager.core.common.crypto.EncryptedStringConverter;
import com.restaurantmanager.core.hr.payroll.PaymentMethod;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "hr_payout_items")
public class PayoutItemEntity {
    @Id private UUID id;
    @Column(name = "batch_id", nullable = false) private UUID batchId;
    @Column(name = "payslip_id", nullable = false) private UUID payslipId;
    @Column(name = "employee_id", nullable = false) private UUID employeeId;
    @Column(nullable = false, precision = 14, scale = 2) private BigDecimal amount;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PaymentMethod method;
    @Column(name = "account_name", nullable = false, length = 160) private String accountName;
    /** Encrypted at rest. */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "account_number", nullable = false, length = 255) private String accountNumber;
    @Column(name = "destination_code", nullable = false, length = 20) private String destinationCode;
    @Column(name = "destination_label", nullable = false, length = 160) private String destinationLabel;
    @Column(name = "destination_fingerprint", nullable = false, length = 64) private String destinationFingerprint;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private PayoutItemStatus status = PayoutItemStatus.QUEUED;
    @Column(nullable = false) private int attempt = 1;
    @Column(nullable = false, unique = true, length = 60) private String reference;
    @Column(name = "recipient_code", length = 60) private String recipientCode;
    @Column(name = "provider_transfer_code", length = 60) private String providerTransferCode;
    @Column(name = "provider_status", length = 30) private String providerStatus;
    @Column(name = "status_unknown", nullable = false) private boolean statusUnknown;
    @Column(name = "failure_reason", length = 500) private String failureReason;
    @Column(name = "sent_at") private Instant sentAt;
    @Column(name = "last_checked_at") private Instant lastCheckedAt;
    @Column(name = "completed_at") private Instant completedAt;
    @Version private long version;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    /** Assigns the id up front, so the first reference can be derived from it before saving. */
    public void assignId() { if (id == null) id = UUID.randomUUID(); }

    public UUID getId() { return id; }
    public UUID getBatchId() { return batchId; }
    public void setBatchId(UUID batchId) { this.batchId = batchId; }
    public UUID getPayslipId() { return payslipId; }
    public void setPayslipId(UUID payslipId) { this.payslipId = payslipId; }
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID employeeId) { this.employeeId = employeeId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public PaymentMethod getMethod() { return method; }
    public void setMethod(PaymentMethod method) { this.method = method; }
    public String getAccountName() { return accountName; }
    public void setAccountName(String accountName) { this.accountName = accountName; }
    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }
    public String getDestinationCode() { return destinationCode; }
    public void setDestinationCode(String destinationCode) { this.destinationCode = destinationCode; }
    public String getDestinationLabel() { return destinationLabel; }
    public void setDestinationLabel(String destinationLabel) { this.destinationLabel = destinationLabel; }
    public String getDestinationFingerprint() { return destinationFingerprint; }
    public void setDestinationFingerprint(String destinationFingerprint) { this.destinationFingerprint = destinationFingerprint; }
    public PayoutItemStatus getStatus() { return status; }
    public void setStatus(PayoutItemStatus status) { this.status = status; }
    public int getAttempt() { return attempt; }
    public void setAttempt(int attempt) { this.attempt = attempt; }
    public String getReference() { return reference; }
    public void setReference(String reference) { this.reference = reference; }
    public String getRecipientCode() { return recipientCode; }
    public void setRecipientCode(String recipientCode) { this.recipientCode = recipientCode; }
    public String getProviderTransferCode() { return providerTransferCode; }
    public void setProviderTransferCode(String providerTransferCode) { this.providerTransferCode = providerTransferCode; }
    public String getProviderStatus() { return providerStatus; }
    public void setProviderStatus(String providerStatus) { this.providerStatus = providerStatus; }
    public boolean isStatusUnknown() { return statusUnknown; }
    public void setStatusUnknown(boolean statusUnknown) { this.statusUnknown = statusUnknown; }
    public String getFailureReason() { return failureReason; }
    public void setFailureReason(String failureReason) { this.failureReason = failureReason; }
    public Instant getSentAt() { return sentAt; }
    public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public void setLastCheckedAt(Instant lastCheckedAt) { this.lastCheckedAt = lastCheckedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public long getVersion() { return version; }
}
