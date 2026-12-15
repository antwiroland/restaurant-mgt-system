package com.restaurantmanager.core.store.document;

import com.restaurantmanager.core.store.document.StoreDocumentEntity.OwnerType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StoreDocumentRepository extends JpaRepository<StoreDocumentEntity, UUID> {
    List<StoreDocumentEntity> findByOwnerTypeAndOwnerIdOrderByUploadedAtAsc(OwnerType ownerType, UUID ownerId);

    List<StoreDocumentEntity> findByOwnerTypeAndOwnerIdIn(OwnerType ownerType, Collection<UUID> ownerIds);
}
