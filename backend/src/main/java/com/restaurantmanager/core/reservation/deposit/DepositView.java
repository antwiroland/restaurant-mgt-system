package com.restaurantmanager.core.reservation.deposit;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A reservation's deposit, for the guest and for staff. Amounts come from the ledger.
 *
 * @param refundDue held money on a closed booking that still has to be handed back (cash deposits are refunded
 *                  at the counter)
 * @param ifCancelledNow what cancelling at this moment would refund and keep (null when it cannot be cancelled)
 */
public record DepositView(
        BigDecimal required,
        DepositStatus status,
        BigDecimal paid,
        BigDecimal held,
        BigDecimal applied,
        BigDecimal refunded,
        BigDecimal retained,
        BigDecimal outstanding,
        Instant payBy,
        boolean deductible,
        boolean refundDue,
        String policy,
        CancellationQuote ifCancelledNow
) {
    public record CancellationQuote(boolean free, BigDecimal refund, BigDecimal fee, BigDecimal kept, BigDecimal owed) {
    }
}
