package com.restaurantmanager.core.payment;

/**
 * Told when a reservation deposit payment (a payment with no order) changes status, after the payment is saved.
 * Implemented by the reservation module; keeps the payment module free of reservation logic.
 */
public interface ReservationDepositPayments {
    void onDepositStatusChanged(PaymentEntity payment, PaymentStatus previous);
}
