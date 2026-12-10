package com.restaurantmanager.core.promotion;

public enum DiscountType {
    PERCENTAGE,
    FLAT,
    /** Waives the order's delivery fee; discountValue is ignored. Delivery orders only. */
    FREE_DELIVERY
}
