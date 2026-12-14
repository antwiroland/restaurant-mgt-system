package com.restaurantmanager.core.kitchen;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * Granular kitchen permissions, stored by enum name in {@code kitchen_user_permissions} and exposed by {@link #code()}.
 * Effective permissions are the role defaults ({@link KitchenAccessService#defaultsFor}) plus per-user grants, so an
 * admin can let, say, one cashier mark tickets ready at a small branch without giving every cashier the kitchen.
 */
public enum KitchenPermission {
    VIEW_ORDERS("kitchen.orders.view", "Open the kitchen display and see kitchen tickets"),
    UPDATE_ORDERS("kitchen.orders.update", "Start preparing orders and mark them ready"),
    MANAGE_DISPLAY("kitchen.display.manage", "Mark single items ready or not ready on the kitchen display"),
    RECEIVE_ITEMS("kitchen.items.receive", "Receive stock into the kitchen: sign for store waybills of kitchen supplies and record restocks"),
    VIEW_STOCK("kitchen.stock.view", "See kitchen stock, recipes and kitchen stock receipts");

    private final String code;
    private final String description;

    KitchenPermission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    public String code() {
        return code;
    }

    public String description() {
        return description;
    }

    public static Optional<KitchenPermission> fromCode(String value) {
        return Arrays.stream(values()).filter(p -> p.code.equals(value) || p.name().equals(value)).findFirst();
    }

    /** Chefs run the kitchen: every kitchen permission, and nothing outside it (no admin, HR, cashier or store management). */
    static final Set<KitchenPermission> CHEF_DEFAULTS = EnumSet.allOf(KitchenPermission.class);

    /** Managers oversee the kitchen of their branch. */
    static final Set<KitchenPermission> MANAGER_DEFAULTS = EnumSet.allOf(KitchenPermission.class);
}
