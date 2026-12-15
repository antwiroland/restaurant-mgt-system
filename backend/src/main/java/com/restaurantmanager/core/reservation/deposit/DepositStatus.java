package com.restaurantmanager.core.reservation.deposit;

/** Summary of where a reservation's deposit stands. The ledger is the record; this is kept in step with it. */
public enum DepositStatus {
    /** No deposit asked for. */
    NONE,
    /** Asked for, not yet paid. */
    DUE,
    /** Paid and held. */
    PAID,
    /** Taken off the guest's bill. */
    APPLIED,
    /** Given back in full. */
    REFUNDED,
    /** Kept in full as a cancellation or no-show fee. */
    RETAINED,
    /** Part kept as a fee, the rest given back. */
    PARTIALLY_REFUNDED
}
