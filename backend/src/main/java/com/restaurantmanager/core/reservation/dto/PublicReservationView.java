package com.restaurantmanager.core.reservation.dto;

import com.restaurantmanager.core.reservation.ReservationStatus;

import java.time.Instant;

/** What the holder of a management code sees. No internal ids; the phone is masked. */
public record PublicReservationView(
        String reference,
        ReservationStatus status,
        Instant reservedAt,
        int durationMins,
        int partySize,
        String tableNumber,
        String tableZone,
        String customerName,
        String customerPhoneMasked,
        String notes,
        boolean cancellable,
        Instant cancelledAt,
        com.restaurantmanager.core.reservation.deposit.DepositView deposit
) {
}
