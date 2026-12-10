package com.restaurantmanager.core.order.dto;

import com.restaurantmanager.core.order.OrderType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderCreateRequest(
        @NotNull OrderType type,
        UUID tableId,
        String tableToken,
        @NotEmpty List<@Valid OrderCreateItemRequest> items,
        String deliveryAddress,
        Instant pickupTime,
        Instant estimatedDeliveryTime,
        UUID groupSessionId,
        String notes,
        String promoCode,
        @Min(0) Integer loyaltyPointsToRedeem,
        UUID deliveryZoneId,
        @jakarta.validation.constraints.DecimalMin("0.00") java.math.BigDecimal tipAmount,
        /** Optional: the branch to send this order to (customer apps). Staff and dine-in orders ignore it. */
        UUID branchId,
        /** Staff (POS) only: who the order is for. Customers' own name/phone come from their account. */
        @jakarta.validation.constraints.Size(max = 120) String customerName,
        @jakarta.validation.constraints.Size(max = 20) String customerPhone
) {
    public OrderCreateRequest(OrderType type, UUID tableId, String tableToken, List<OrderCreateItemRequest> items,
                              String deliveryAddress, Instant pickupTime, Instant estimatedDeliveryTime,
                              UUID groupSessionId, String notes, String promoCode, Integer loyaltyPointsToRedeem,
                              UUID deliveryZoneId, java.math.BigDecimal tipAmount, UUID branchId) {
        this(type, tableId, tableToken, items, deliveryAddress, pickupTime, estimatedDeliveryTime, groupSessionId, notes,
                promoCode, loyaltyPointsToRedeem, deliveryZoneId, tipAmount, branchId, null, null);
    }

    public OrderCreateRequest(OrderType type, UUID tableId, String tableToken, List<OrderCreateItemRequest> items,
                              String deliveryAddress, Instant pickupTime, Instant estimatedDeliveryTime,
                              UUID groupSessionId, String notes, String promoCode, Integer loyaltyPointsToRedeem,
                              UUID deliveryZoneId, java.math.BigDecimal tipAmount) {
        this(type, tableId, tableToken, items, deliveryAddress, pickupTime, estimatedDeliveryTime, groupSessionId, notes,
                promoCode, loyaltyPointsToRedeem, deliveryZoneId, tipAmount, null);
    }

    public OrderCreateRequest(OrderType type, UUID tableId, String tableToken, List<OrderCreateItemRequest> items,
                              String deliveryAddress, Instant pickupTime, Instant estimatedDeliveryTime,
                              UUID groupSessionId, String notes, String promoCode, Integer loyaltyPointsToRedeem,
                              UUID deliveryZoneId) {
        this(type, tableId, tableToken, items, deliveryAddress, pickupTime, estimatedDeliveryTime, groupSessionId, notes,
                promoCode, loyaltyPointsToRedeem, deliveryZoneId, null);
    }

    public OrderCreateRequest(OrderType type, UUID tableId, String tableToken, List<OrderCreateItemRequest> items,
                              String deliveryAddress, Instant pickupTime, Instant estimatedDeliveryTime,
                              UUID groupSessionId, String notes, String promoCode, Integer loyaltyPointsToRedeem) {
        this(type, tableId, tableToken, items, deliveryAddress, pickupTime, estimatedDeliveryTime, groupSessionId, notes,
                promoCode, loyaltyPointsToRedeem, null, null);
    }

    public OrderCreateRequest(OrderType type, UUID tableId, String tableToken, List<OrderCreateItemRequest> items,
                              String deliveryAddress, Instant pickupTime, Instant estimatedDeliveryTime,
                              UUID groupSessionId, String notes) {
        this(type, tableId, tableToken, items, deliveryAddress, pickupTime, estimatedDeliveryTime, groupSessionId, notes,
                null, null, null, null);
    }
}
