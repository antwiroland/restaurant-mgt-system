package com.restaurantmanager.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Technical payment properties (deployment-level). The gateway, its keys, accepted methods and currency are restaurant
 * settings (Settings > Payments / General), not properties.
 */
@ConfigurationProperties(prefix = "payments")
public class PaymentProps {
    private final Paystack paystack = new Paystack();
    private final Reconciliation reconciliation = new Reconciliation();

    public Paystack getPaystack() {
        return paystack;
    }

    public Reconciliation getReconciliation() {
        return reconciliation;
    }

    public static class Paystack {
        private String baseUrl = "https://api.paystack.co";
        /** Paystack needs an email; customers paying by phone get a synthetic address at this domain. */
        private String customerEmailDomain = "customers.restaurant.local";
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 15000;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getCustomerEmailDomain() { return customerEmailDomain; }
        public void setCustomerEmailDomain(String customerEmailDomain) { this.customerEmailDomain = customerEmailDomain; }
        public int getConnectTimeoutMs() { return connectTimeoutMs; }
        public void setConnectTimeoutMs(int connectTimeoutMs) { this.connectTimeoutMs = connectTimeoutMs; }
        public int getReadTimeoutMs() { return readTimeoutMs; }
        public void setReadTimeoutMs(int readTimeoutMs) { this.readTimeoutMs = readTimeoutMs; }
    }

    /** How often pending payments are re-checked; after how long is a restaurant setting (Settings > Payments). */
    public static class Reconciliation {
        private boolean enabled = true;
        private int batchSize = 200;
        private long fixedDelayMs = 60000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
        public long getFixedDelayMs() { return fixedDelayMs; }
        public void setFixedDelayMs(long fixedDelayMs) { this.fixedDelayMs = fixedDelayMs; }
    }
}
