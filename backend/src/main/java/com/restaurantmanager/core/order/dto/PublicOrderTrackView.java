package com.restaurantmanager.core.order.dto;

import com.restaurantmanager.core.order.CustomerOrderProgress;
import com.restaurantmanager.core.order.OrderStatus;
import com.restaurantmanager.core.order.OrderType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Public order tracking. Anyone with the tracking code sees progress, items and totals. Personal and handover
 * details ({@link Private}) are only filled in after the phone on the order has been verified by SMS code.
 */
public record PublicOrderTrackView(
        String trackingCode,
        OrderType type,
        OrderStatus status,
        CustomerOrderProgress.Progress progress,
        String paymentStatus,
        String branchName,
        Instant placedAt,
        Instant updatedAt,
        Instant estimatedReadyAt,
        String cancelReason,
        List<Item> items,
        BigDecimal subtotal,
        BigDecimal discountTotal,
        BigDecimal deliveryFee,
        BigDecimal total,
        /** Masked phone the verification code would go to, or null when the order has no phone. */
        String verificationPhoneMasked,
        boolean verified,
        Private details
) {
    public record Item(String name, int quantity, List<String> options) {
    }

    public record Private(
            String customerName,
            String customerPhone,
            String deliveryAddress,
            String pickupCode,
            Double riderLatitude,
            Double riderLongitude,
            Instant riderLocationAt
    ) {
    }
}
