package com.restaurantmanager.core.kitchen;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface KitchenUserPermissionRepository extends JpaRepository<KitchenUserPermissionEntity, KitchenUserPermissionEntity.Key> {
    List<KitchenUserPermissionEntity> findByUserId(UUID userId);

    List<KitchenUserPermissionEntity> findByUserIdIn(Collection<UUID> userIds);
}
