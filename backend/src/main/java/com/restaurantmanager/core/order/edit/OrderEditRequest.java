package com.restaurantmanager.core.order.edit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * The full list of items the order should have after the edit. A line with {@code itemId} is an existing line
 * (quantity and notes may change; to change its options, remove it and add a new line); a line without is new and is
 * priced at today's price. Existing lines left out are removed.
 *
 * @param version       the order's {@code editVersion} the edit was made against
 * @param removePromo   drop the promo code (needed when it no longer applies to the edited order)
 * @param overrideToken manager approval, required from cashiers for removals once the kitchen has the order, for
 *                      orders being prepared, and when money has to be refunded
 */
public record OrderEditRequest(
        @NotNull Integer version,
        @NotEmpty @Size(max = 100) List<@Valid Line> items,
        Boolean removePromo,
        @Size(max = 500) String reason,
        String overrideToken
) {
    public record Line(
            UUID itemId,
            @NotNull UUID menuItemId,
            @NotNull @Min(1) @Max(999) Integer quantity,
            @Size(max = 500) String notes,
            List<UUID> modifierOptionIds
    ) {
    }

    public boolean removePromoOrFalse() {
        return Boolean.TRUE.equals(removePromo);
    }
}
