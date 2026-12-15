package com.restaurantmanager.core.reservation.deposit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/** Deposit and cancellation policy. The row with no branch is the default; a branch row overrides it. */
@Entity
@Table(name = "reservation_payment_settings")
public class ReservationPaymentSettingsEntity {
    public enum PaymentMode { NONE, OPTIONAL, REQUIRED }

    public enum DepositType { FIXED, PER_GUEST }

    public enum FeeType { NONE, FIXED, PERCENT_OF_DEPOSIT }

    public enum ShortfallPolicy { WAIVE, RECORD_OUTSTANDING }

    @Id
    private UUID id;

    @Column(name = "branch_id")
    private UUID branchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_mode", nullable = false, length = 10)
    private PaymentMode paymentMode = PaymentMode.NONE;

    @Enumerated(EnumType.STRING)
    @Column(name = "deposit_type", nullable = false, length = 10)
    private DepositType depositType = DepositType.FIXED;

    @Column(name = "deposit_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal depositAmount = BigDecimal.ZERO;

    @Column(name = "min_party_size", nullable = false)
    private int minPartySize = 1;

    @Column(name = "payment_hold_mins", nullable = false)
    private int paymentHoldMins = 15;

    @Column(name = "deposit_deductible", nullable = false)
    private boolean depositDeductible = true;

    @Column(name = "free_cancel_window_mins", nullable = false)
    private int freeCancelWindowMins = 1440;

    @Column(name = "refund_within_window", nullable = false)
    private boolean refundWithinWindow = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "late_cancel_fee_type", nullable = false, length = 20)
    private FeeType lateCancelFeeType = FeeType.NONE;

    @Column(name = "late_cancel_fee_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal lateCancelFeeValue = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "no_show_fee_type", nullable = false, length = 20)
    private FeeType noShowFeeType = FeeType.NONE;

    @Column(name = "no_show_fee_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal noShowFeeValue = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(name = "shortfall_policy", nullable = false, length = 20)
    private ShortfallPolicy shortfallPolicy = ShortfallPolicy.WAIVE;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        updatedAt = Instant.now();
    }

    /** Deposit for a party of this size (0 when deposits are off or the party is below the threshold). */
    public BigDecimal depositFor(int partySize) {
        if (paymentMode == PaymentMode.NONE || partySize < minPartySize || depositAmount.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal amount = depositType == DepositType.PER_GUEST
                ? depositAmount.multiply(BigDecimal.valueOf(partySize))
                : depositAmount;
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    /** A fee of this type and value, for a booking whose deposit is {@code deposit}. */
    public static BigDecimal fee(FeeType type, BigDecimal value, BigDecimal deposit) {
        return switch (type) {
            case NONE -> BigDecimal.ZERO;
            case FIXED -> value.setScale(2, RoundingMode.HALF_UP);
            case PERCENT_OF_DEPOSIT -> deposit.multiply(value).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        };
    }

    public UUID getId() { return id; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public PaymentMode getPaymentMode() { return paymentMode; }
    public void setPaymentMode(PaymentMode paymentMode) { this.paymentMode = paymentMode; }
    public DepositType getDepositType() { return depositType; }
    public void setDepositType(DepositType depositType) { this.depositType = depositType; }
    public BigDecimal getDepositAmount() { return depositAmount; }
    public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }
    public int getMinPartySize() { return minPartySize; }
    public void setMinPartySize(int minPartySize) { this.minPartySize = minPartySize; }
    public int getPaymentHoldMins() { return paymentHoldMins; }
    public void setPaymentHoldMins(int paymentHoldMins) { this.paymentHoldMins = paymentHoldMins; }
    public boolean isDepositDeductible() { return depositDeductible; }
    public void setDepositDeductible(boolean depositDeductible) { this.depositDeductible = depositDeductible; }
    public int getFreeCancelWindowMins() { return freeCancelWindowMins; }
    public void setFreeCancelWindowMins(int freeCancelWindowMins) { this.freeCancelWindowMins = freeCancelWindowMins; }
    public boolean isRefundWithinWindow() { return refundWithinWindow; }
    public void setRefundWithinWindow(boolean refundWithinWindow) { this.refundWithinWindow = refundWithinWindow; }
    public FeeType getLateCancelFeeType() { return lateCancelFeeType; }
    public void setLateCancelFeeType(FeeType lateCancelFeeType) { this.lateCancelFeeType = lateCancelFeeType; }
    public BigDecimal getLateCancelFeeValue() { return lateCancelFeeValue; }
    public void setLateCancelFeeValue(BigDecimal lateCancelFeeValue) { this.lateCancelFeeValue = lateCancelFeeValue; }
    public FeeType getNoShowFeeType() { return noShowFeeType; }
    public void setNoShowFeeType(FeeType noShowFeeType) { this.noShowFeeType = noShowFeeType; }
    public BigDecimal getNoShowFeeValue() { return noShowFeeValue; }
    public void setNoShowFeeValue(BigDecimal noShowFeeValue) { this.noShowFeeValue = noShowFeeValue; }
    public ShortfallPolicy getShortfallPolicy() { return shortfallPolicy; }
    public void setShortfallPolicy(ShortfallPolicy shortfallPolicy) { this.shortfallPolicy = shortfallPolicy; }
    public UUID getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(UUID updatedBy) { this.updatedBy = updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
