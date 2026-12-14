package com.restaurantmanager.core.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentSettingsRepository extends JpaRepository<PaymentSettingsEntity, Integer> {
}
