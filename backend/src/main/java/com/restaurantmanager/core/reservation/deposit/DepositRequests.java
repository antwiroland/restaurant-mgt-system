package com.restaurantmanager.core.reservation.deposit;

import com.restaurantmanager.core.payment.PaymentMethod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public final class DepositRequests {
    private DepositRequests() {
    }

    /** Pay a deposit. Guests identify the booking with its code; owners and staff by id. */
    public record Pay(@Size(max = 40) String code, @NotNull PaymentMethod method, @Size(max = 25) String momoPhone) {
    }

    public record Verify(@NotBlank @Size(max = 40) String code, @NotNull UUID paymentId) {
    }

    /** Staff: take a reservation's deposit off a bill. {@code reservation} is the reference (R-XXXXXX) or the code. */
    public record Apply(@NotBlank @Size(max = 40) String reservation) {
    }

    public record ApplyResult(UUID reservationId, String reference, BigDecimal applied, BigDecimal refunded,
                              BigDecimal orderOutstanding) {
    }

    public record Settings(
            @NotNull ReservationPaymentSettingsEntity.PaymentMode paymentMode,
            @NotNull ReservationPaymentSettingsEntity.DepositType depositType,
            @NotNull @DecimalMin("0") BigDecimal depositAmount,
            @Min(1) @Max(100) int minPartySize,
            @Min(5) @Max(1440) int paymentHoldMins,
            boolean depositDeductible,
            @Min(0) @Max(43200) int freeCancelWindowMins,
            boolean refundWithinWindow,
            @NotNull ReservationPaymentSettingsEntity.FeeType lateCancelFeeType,
            @NotNull @DecimalMin("0") BigDecimal lateCancelFeeValue,
            @NotNull ReservationPaymentSettingsEntity.FeeType noShowFeeType,
            @NotNull @DecimalMin("0") BigDecimal noShowFeeValue,
            @NotNull ReservationPaymentSettingsEntity.ShortfallPolicy shortfallPolicy
    ) {
    }

    public record SettingsResponse(UUID id, UUID branchId, Settings settings, String policy, java.time.Instant updatedAt) {
    }

    /** What a party of this size at this table would pay to book. */
    public record Policy(ReservationPaymentSettingsEntity.PaymentMode paymentMode, BigDecimal deposit, boolean deductible,
                         int paymentHoldMins, String policy) {
    }

    public record LedgerLine(String type, BigDecimal amount, UUID paymentId, UUID orderId, String note, java.time.Instant at) {
    }

    public record Report(java.time.Instant from, java.time.Instant to, BigDecimal received, BigDecimal applied,
                         BigDecimal refunded, BigDecimal retained, BigDecimal outstanding, BigDecimal waived,
                         long depositsReceived) {
    }
}
