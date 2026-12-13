package com.restaurantmanager.core.hr.payroll.disbursement;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Sends money to employees (bank account or Mobile Money wallet).
 *
 * <p>Outcome rules every implementation follows:
 * <ul>
 *   <li>{@link Rejected}: the provider definitely did not create a transfer (validation error, bad account, ...).</li>
 *   <li>{@link Unavailable}: the outcome is unknown (timeout, network error, 5xx). The caller must check the transfer's
 *   real status with {@link #verifyTransfer} before doing anything else with that payment.</li>
 * </ul>
 */
public interface PayoutProvider {
    /** Short name stored on batches, e.g. "paystack"; "none" when no provider is configured. */
    String name();

    /** Whether real transfers can be sent. */
    boolean configured();

    /** Why transfers cannot be sent (shown to HR) when not configured. */
    String unavailableReason();

    List<Bank> banks(String currency);

    /** Registers the destination and returns the provider's recipient code. */
    String createRecipient(Recipient recipient);

    TransferResult sendTransfer(String reference, BigDecimal amount, String currency, String recipientCode, String reason);

    /** The transfer's current state, or empty when the provider has no transfer with this reference. */
    Optional<TransferResult> verifyTransfer(String reference);

    /** Mobile Money network names used on payout details, mapped to the provider's code; empty when unsupported. */
    Optional<String> mobileMoneyCode(String network);

    record Bank(String code, String name, String type) {}

    record Recipient(boolean mobileMoney, String accountName, String accountNumber, String code, String currency) {}

    /** {@code state}: what the provider status means for us. {@code providerStatus}: the provider's own word. */
    record TransferResult(State state, String providerStatus, String transferCode, String message) {}

    enum State { PROCESSING, SUCCESSFUL, FAILED, REVERSED }

    /** The provider definitely did not act on the request. */
    class Rejected extends RuntimeException {
        public Rejected(String message) {
            super(message);
        }
    }

    /** The provider could not be reached or answered with an error: the outcome is unknown. */
    class Unavailable extends RuntimeException {
        public Unavailable(String message) {
            super(message);
        }
    }
}
