package com.restaurantmanager.core.payment;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.config.PaymentProps;
import com.restaurantmanager.core.settings.EffectiveSettings;
import com.restaurantmanager.core.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Routes payment calls to the gateway chosen in Settings > Payments, read on every call so a change (switching to
 * Paystack, a new key, other channels) applies without a restart. "Simulated" keeps the offline stub that approves
 * payments without moving money, as the old stub mode did.
 */
@Component
public class SettingsPaystackClient implements PaystackClient {
    private static final Logger log = LoggerFactory.getLogger(SettingsPaystackClient.class);

    private final SettingsService settings;
    private final PaymentProps props;
    private final StubPaystackClient stub = new StubPaystackClient();
    private volatile HttpPaystackClient live;
    private volatile long liveVersion = -1;

    public SettingsPaystackClient(SettingsService settings, PaymentProps props) {
        this.settings = settings;
        this.props = props;
    }

    private PaystackClient current() {
        EffectiveSettings.Payments p = settings.payments();
        if (!p.paystack()) return stub;
        if (p.paystackSecretKey() == null) throw new ApiException(503, "Online payments are not set up yet (Settings > Payments)");
        HttpPaystackClient client = live;
        if (client == null || liveVersion != p.version()) {
            client = new HttpPaystackClient(props.getPaystack(), p.paystackSecretKey(), p.callbackUrl(), p.onlineChannels());
            live = client;
            liveVersion = p.version();
            log.info("Paystack client ready ({} mode)", p.paystackEnvironment().toLowerCase(java.util.Locale.ROOT));
        }
        return client;
    }

    @Override
    public InitiateResult initiate(String idempotencyKey, BigDecimal amount, String currency, String momoPhone) {
        return current().initiate(idempotencyKey, amount, currency, momoPhone);
    }

    @Override
    public VerifyResult verify(String reference) {
        return current().verify(reference);
    }

    @Override
    public RefundResult refund(String reference, BigDecimal amount, String currency) {
        return current().refund(reference, amount, currency);
    }
}
