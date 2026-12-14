package com.restaurantmanager.core.settings;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EmailSettingsRepository extends JpaRepository<EmailSettingsEntity, Integer> {
}
