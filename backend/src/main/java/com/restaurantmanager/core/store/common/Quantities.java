package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.store.catalog.StoreUnitEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Validation and formatting of stock quantities (three decimal places, whole numbers for countable units). */
public final class Quantities {
    public static final int SCALE = 3;

    private Quantities() {
    }

    /** A positive quantity in {@code unit}: at most three decimals, and whole when the unit is countable. */
    public static BigDecimal positive(BigDecimal value, StoreUnitEntity unit, String label) {
        if (value == null || value.signum() <= 0) {
            throw new ApiException(400, label + " must be greater than zero");
        }
        return checked(value, unit, label);
    }

    /** Zero or more. */
    public static BigDecimal nonNegative(BigDecimal value, StoreUnitEntity unit, String label) {
        if (value == null || value.signum() < 0) {
            throw new ApiException(400, label + " cannot be negative");
        }
        return checked(value, unit, label);
    }

    /** Any non-zero signed quantity (adjustments). */
    public static BigDecimal nonZero(BigDecimal value, StoreUnitEntity unit, String label) {
        if (value == null || value.signum() == 0) {
            throw new ApiException(400, label + " cannot be zero");
        }
        return checked(value, unit, label);
    }

    private static BigDecimal checked(BigDecimal value, StoreUnitEntity unit, String label) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > SCALE) {
            throw new ApiException(400, label + " can have at most " + SCALE + " decimal places");
        }
        if (unit != null && !unit.isAllowsDecimal() && stripped.scale() > 0) {
            throw new ApiException(400, label + " must be a whole number of " + unit.getName().toLowerCase() + "s");
        }
        return value.setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    public static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(SCALE) : value;
    }

    /** "12", "2.5" — for messages. */
    public static String plain(BigDecimal value) {
        return value == null ? "0" : value.stripTrailingZeros().toPlainString();
    }
}
