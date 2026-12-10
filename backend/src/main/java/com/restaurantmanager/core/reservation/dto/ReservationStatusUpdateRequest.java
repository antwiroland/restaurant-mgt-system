package com.restaurantmanager.core.reservation.dto;

import com.restaurantmanager.core.reservation.ReservationStatus;
import jakarta.validation.constraints.NotNull;

public record ReservationStatusUpdateRequest(
        @NotNull ReservationStatus status,
        /** CANCELLED / NO_SHOW: refund the whole deposit and charge no fee (for example, the restaurant cancelled). */
        Boolean waiveFees) {
    public ReservationStatusUpdateRequest(ReservationStatus status) {
        this(status, null);
    }

    public boolean waiveFeesOrFalse() {
        return Boolean.TRUE.equals(waiveFees);
    }
}
