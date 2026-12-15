package com.restaurantmanager.core.payment;

import com.restaurantmanager.core.config.PaymentProps;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PendingPaymentReconciliationJob {
    private final PaymentService paymentService;
    private final PaymentProps paymentProps;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public PendingPaymentReconciliationJob(PaymentService paymentService, PaymentProps paymentProps,
                                           com.restaurantmanager.core.settings.SettingsService settings) {
        this.paymentService = paymentService;
        this.paymentProps = paymentProps;
        this.settings = settings;
    }

    @Scheduled(fixedDelayString = "${payments.reconciliation.fixed-delay-ms:60000}")
    public void run() {
        PaymentProps.Reconciliation cfg = paymentProps.getReconciliation();
        if (!cfg.isEnabled()) {
            return;
        }
        paymentService.reconcilePendingPayments(settings.payments().pendingCheckAfterMinutes(), cfg.getBatchSize());
    }
}
