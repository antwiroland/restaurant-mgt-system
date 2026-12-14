package com.restaurantmanager.core.payment;

import com.restaurantmanager.core.config.PaymentProps;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** The Paystack client is {@link SettingsPaystackClient}: it follows Settings > Payments at runtime. */
@Configuration
@EnableConfigurationProperties(PaymentProps.class)
public class PaymentConfig {
}
