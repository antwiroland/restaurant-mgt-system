package com.restaurantmanager.core.store.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StoreUserPermissionRepository extends JpaRepository<StoreUserPermissionEntity, StoreUserPermissionEntity.Key> {
    List<StoreUserPermissionEntity> findByUserId(UUID userId);

    List<StoreUserPermissionEntity> findByUserIdIn(Collection<UUID> userIds);
}
