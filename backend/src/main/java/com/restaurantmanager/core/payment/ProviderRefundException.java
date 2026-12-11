package com.restaurantmanager.core.payment;

import com.restaurantmanager.core.common.ApiException;

/**
 * The payment provider did not accept a refund (rejected or unreachable). Nothing was recorded, so a caller that can
 * leave the money held for a later retry may catch it without rolling back its own work.
 */
public class ProviderRefundException extends ApiException {
    public ProviderRefundException(String message) {
        super(502, message);
    }
}
