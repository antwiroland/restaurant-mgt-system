package com.restaurantmanager.core.reservation.dto;

import com.restaurantmanager.core.reservation.ReservationStatus;

import java.time.Instant;
import java.util.UUID;

public record ReservationResponse(
        UUID id,
        UUID tableId,
        String tableNumber,
        String customerName,
        String customerPhone,
        int partySize,
        Instant reservedAt,
        int durationMins,
        ReservationStatus status,
        String notes,
        /** Non-secret label, e.g. "R-7KQ4M2". */
        String reference,
        /**
         * Management code ("RSV-XXXXX-XXXXX"). Only returned to whoever just created the reservation and to the
         * signed-in owner; never in staff lists.
         */
        String manageCode,
        Instant cancelledAt,
        /** Deposit this booking needs (0 = none). */
        java.math.BigDecimal depositRequired,
        com.restaurantmanager.core.reservation.deposit.DepositStatus depositStatus,
        /** PENDING_PAYMENT only: released if the deposit is not paid by then. */
        Instant paymentDueBy
) {
}
