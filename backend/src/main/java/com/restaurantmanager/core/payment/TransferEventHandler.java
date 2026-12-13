package com.restaurantmanager.core.payment;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Receives provider webhook events that are not about customer payments (e.g. Paystack {@code transfer.*} events for
 * payroll payouts). The webhook endpoint has already verified the signature.
 */
public interface TransferEventHandler {
    boolean handles(String event);

    void onTransferEvent(JsonNode root);
}
