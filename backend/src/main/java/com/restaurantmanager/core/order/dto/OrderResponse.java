package com.restaurantmanager.core.order.dto;

import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderStatus;
import com.restaurantmanager.core.order.OrderType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        UUID customerUserId,
        OrderType type,
        OrderStatus status,
        UUID branchId,
        String branchName,
        UUID tableId,
        String tableNumber,
        String deliveryAddress,
        Instant pickupTime,
        String pickupCode,
        Instant estimatedDeliveryTime,
        UUID groupSessionId,
        String notes,
        String cancelReason,
        BigDecimal subtotal,
        BigDecimal total,
        Instant createdAt,
        List<OrderItemResponse> items,
        String promoCode,
        BigDecimal promoDiscount,
        BigDecimal offerDiscount,
        int loyaltyPointsRedeemed,
        BigDecimal loyaltyDiscount,
        BigDecimal manualDiscount,
        BigDecimal deliveryFee,
        BigDecimal discountTotal,
        Instant voidedAt,
        UUID deliveryZoneId,
        UUID riderUserId,
        BigDecimal serviceCharge,
        BigDecimal taxTotal,
        boolean taxInclusive,
        BigDecimal tipAmount,
        List<com.restaurantmanager.core.billing.BillingService.TaxLine> taxLines,
        /** Name and phone a QR guest gave (staff only; never on public views). */
        String guestName,
        String guestPhone,
        /** Course dining: the meal and course this order belongs to (null for ordinary orders). */
        UUID diningOrderId,
        UUID diningOrderCourseId,
        String kitchenStation,
        String customerName,
        String customerPhone,
        OrderChannel channel,
        /** "TRK-XXXX-XXXX" for pickup/delivery orders; shown to the owner and staff. */
        String trackingCode,
        /** Delivery fee removed by a free-delivery promo code; {@code deliveryFee} is after it. */
        BigDecimal deliveryFeeWaived,
        /** Send back when editing the items, so an edit made on an out-of-date copy is refused. */
        int editVersion
) {
}
