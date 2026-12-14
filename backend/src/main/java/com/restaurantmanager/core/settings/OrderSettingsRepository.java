package com.restaurantmanager.core.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OrderSettingsRepository extends JpaRepository<OrderSettingsEntity, UUID> {
    java.util.Optional<OrderSettingsEntity> findFirstByBranchIdIsNull();

    java.util.Optional<OrderSettingsEntity> findByBranchId(UUID branchId);

    java.util.List<OrderSettingsEntity> findByBranchIdIsNotNull();
}
