package com.restaurantmanager.core.hr.payroll.disbursement;

import com.restaurantmanager.core.config.PaymentProps;
import com.restaurantmanager.core.settings.EffectiveSettings;
import com.restaurantmanager.core.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * The payroll payout provider chosen in Settings > Payroll, read on every call so switching it on (or a new Paystack
 * key in Settings > Payments) applies without a restart. With no provider, or Paystack without a valid key, it is the
 * {@link UnconfiguredPayoutProvider}: batches can be prepared and approved but nothing is sent.
 */
@Component
public class PayoutProviderConfig implements PayoutProvider {
    private static final Logger log = LoggerFactory.getLogger(PayoutProviderConfig.class);
    private static final UnconfiguredPayoutProvider NONE = new UnconfiguredPayoutProvider("No payout provider is configured. "
            + "Choose Paystack in Settings > Payroll (with the Paystack secret key in Settings > Payments) to send salaries; "
            + "until then pay outside the system and record the payment.");
    private static final UnconfiguredPayoutProvider NO_KEY = new UnconfiguredPayoutProvider(
            "Payroll payouts are set to Paystack, but there is no valid Paystack secret key in Settings > Payments.");

    private final SettingsService settings;
    private final PaymentProps props;
    private volatile PaystackPayoutProvider paystack;
    private volatile String paystackKey;

    public PayoutProviderConfig(SettingsService settings, PaymentProps props) {
        this.settings = settings;
        this.props = props;
    }

    private PayoutProvider current() {
        if (!"PAYSTACK".equals(settings.payroll().disbursementProvider())) return NONE;
        EffectiveSettings.Payments payments = settings.payments();
        String key = payments.paystackSecretKey();
        if (key == null || !key.startsWith("sk_")) return NO_KEY;
        PaystackPayoutProvider client = paystack;
        if (client == null || !key.equals(paystackKey)) {
            PaymentProps.Paystack p = props.getPaystack();
            client = new PaystackPayoutProvider(key, p.getBaseUrl(), p.getConnectTimeoutMs(), p.getReadTimeoutMs());
            paystack = client;
            paystackKey = key;
            log.info("Payroll payouts use Paystack transfers at {}", p.getBaseUrl());
        }
        return client;
    }

    @Override public String name() { return current().name(); }
    @Override public boolean configured() { return current().configured(); }
    @Override public String unavailableReason() { return current().unavailableReason(); }
    @Override public List<Bank> banks(String currency) { return current().banks(currency); }
    @Override public String createRecipient(Recipient recipient) { return current().createRecipient(recipient); }

    @Override
    public TransferResult sendTransfer(String reference, BigDecimal amount, String currency, String recipientCode, String reason) {
        return current().sendTransfer(reference, amount, currency, recipientCode, reason);
    }

    @Override public Optional<TransferResult> verifyTransfer(String reference) { return current().verifyTransfer(reference); }
    @Override public Optional<String> mobileMoneyCode(String network) { return current().mobileMoneyCode(network); }
}
