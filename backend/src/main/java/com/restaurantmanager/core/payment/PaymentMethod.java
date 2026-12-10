package com.restaurantmanager.core.payment;

public enum PaymentMethod {
    MOBILE_MONEY,
    CARD,
    CASH,
    /**
     * Part of a bill settled from the guest's reservation deposit. No money moves: the deposit itself was the real
     * payment (a payment on the reservation). Never refunded through the provider.
     */
    RESERVATION_DEPOSIT
}
