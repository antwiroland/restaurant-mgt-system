package com.restaurantmanager.core.order;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Cancels pickup orders that were never paid, so they do not hold stock or clutter the POS. */
@Component
public class UnpaidPickupExpiryJob {
    private final OrderService orderService;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public UnpaidPickupExpiryJob(OrderService orderService, com.restaurantmanager.core.settings.SettingsService settings) {
        this.orderService = orderService;
        this.settings = settings;
    }

    @Scheduled(fixedDelayString = "${orders.unpaid-pickup.check-every-ms:60000}")
    public void run() {
        orderService.expireUnpaidPickups(settings.orders(null).unpaidPickupExpiryMinutes()); // Settings > Orders
    }
}
