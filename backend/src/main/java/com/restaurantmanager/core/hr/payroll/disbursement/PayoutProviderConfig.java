package com.restaurantmanager.core.hr.payroll.disbursement;

import com.restaurantmanager.core.config.PaymentProps;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the payout provider: {@code payroll.disbursement.provider} = none (default) or paystack.
 * Paystack payouts reuse the Paystack secret key from the environment ({@code PAYSTACK_SECRET_KEY}) and need a real
 * key ({@code sk_test_...} or {@code sk_live_...}). There is deliberately no simulated provider: without one, batches
 * can be prepared and approved but not sent, and no payslip is marked paid.
 */
@Configuration
public class PayoutProviderConfig {
    private static final Logger log = LoggerFactory.getLogger(PayoutProviderConfig.class);

    @Bean
    @ConditionalOnMissingBean(PayoutProvider.class)
    public PayoutProvider payoutProvider(@Value("${payroll.disbursement.provider:none}") String provider, PaymentProps payments) {
        if ("paystack".equalsIgnoreCase(provider.trim())) {
            PaymentProps.Paystack p = payments.getPaystack();
            String key = p.getSecretKey();
            if (key == null || !key.startsWith("sk_")) {
                log.error("payroll.disbursement.provider=paystack needs a real Paystack secret key (PAYSTACK_SECRET_KEY); payouts are disabled");
                return new UnconfiguredPayoutProvider("Payroll payouts are set to Paystack, but no valid Paystack secret key is configured.");
            }
            log.info("Payroll payouts use Paystack transfers at {}", p.getBaseUrl());
            return new PaystackPayoutProvider(key, p.getBaseUrl(), p.getConnectTimeoutMs(), p.getReadTimeoutMs());
        }
        return new UnconfiguredPayoutProvider("No payout provider is configured. Set PAYROLL_DISBURSEMENT_PROVIDER=paystack "
                + "with a Paystack secret key to send salaries; until then pay outside the system and record the payment.");
    }
}
