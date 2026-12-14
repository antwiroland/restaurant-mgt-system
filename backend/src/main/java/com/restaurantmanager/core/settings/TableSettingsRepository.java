package com.restaurantmanager.core.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface TableSettingsRepository extends JpaRepository<TableSettingsEntity, UUID> {
    java.util.Optional<TableSettingsEntity> findFirstByBranchIdIsNull();

    java.util.Optional<TableSettingsEntity> findByBranchId(UUID branchId);

    java.util.List<TableSettingsEntity> findByBranchIdIsNotNull();
}
