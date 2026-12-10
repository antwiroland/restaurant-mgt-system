package com.restaurantmanager.core.order.edit;

import com.restaurantmanager.core.order.dto.OrderResponse;

import java.math.BigDecimal;

/**
 * Outcome of an edit (or of its preview). Amounts are the server's.
 *
 * @param paid       money received for the order, after refunds
 * @param balanceDue still to pay after the edit (0 when covered)
 * @param refund     money given back because the order now costs less than was paid (preview: what would be)
 * @param needsApproval the edit needs a manager's approval (an override token) from this user
 */
public record OrderEditResult(
        OrderResponse order,
        BigDecimal totalBefore,
        BigDecimal totalAfter,
        BigDecimal paid,
        BigDecimal balanceDue,
        BigDecimal refund,
        boolean needsApproval,
        boolean preview
) {
}
