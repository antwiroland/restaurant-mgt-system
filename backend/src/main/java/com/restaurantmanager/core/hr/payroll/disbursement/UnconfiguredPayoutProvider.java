package com.restaurantmanager.core.hr.payroll.disbursement;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Used when no payout provider is configured: nothing can be sent, and nothing is ever reported as paid. */
public class UnconfiguredPayoutProvider implements PayoutProvider {
    private final String reason;

    public UnconfiguredPayoutProvider(String reason) {
        this.reason = reason;
    }

    @Override public String name() { return "none"; }
    @Override public boolean configured() { return false; }
    @Override public String unavailableReason() { return reason; }
    @Override public List<Bank> banks(String currency) { return List.of(); }

    @Override
    public String createRecipient(Recipient recipient) {
        throw new Rejected(reason);
    }

    @Override
    public TransferResult sendTransfer(String reference, BigDecimal amount, String currency, String recipientCode, String reasonText) {
        throw new Rejected(reason);
    }

    @Override
    public Optional<TransferResult> verifyTransfer(String reference) {
        throw new Unavailable(reason);
    }

    @Override
    public Optional<String> mobileMoneyCode(String network) {
        return PaystackPayoutProvider.momoCode(network);
    }
}
