package com.restaurantmanager.core.settings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SettingsPermissionRepository extends JpaRepository<SettingsPermissionEntity, SettingsPermissionEntity.Key> {
    List<SettingsPermissionEntity> findByUserId(UUID userId);

    List<SettingsPermissionEntity> findByUserIdIn(java.util.Collection<UUID> userIds);

    List<SettingsPermissionEntity> findAllByOrderByUserIdAsc();

    void deleteByUserId(UUID userId);
}
