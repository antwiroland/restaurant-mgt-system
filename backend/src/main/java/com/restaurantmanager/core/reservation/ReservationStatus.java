package com.restaurantmanager.core.reservation;

public enum ReservationStatus {
    /** Waiting for a required deposit; released if not paid in time. */
    PENDING_PAYMENT,
    PENDING,
    CONFIRMED,
    /** Guests have arrived and are at the table. */
    SEATED,
    /** Visit finished. */
    COMPLETED,
    /** Guests did not arrive. */
    NO_SHOW,
    CANCELLED;

    /** Still holds the table: counts for clashes and can be cancelled. */
    public boolean isActive() {
        return this == PENDING_PAYMENT || this == PENDING || this == CONFIRMED;
    }

    /** No further change allowed. */
    public boolean isFinal() {
        return this == COMPLETED || this == NO_SHOW || this == CANCELLED;
    }
}
