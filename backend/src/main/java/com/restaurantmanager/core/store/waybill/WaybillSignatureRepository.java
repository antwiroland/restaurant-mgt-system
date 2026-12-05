package com.restaurantmanager.core.store.waybill;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WaybillSignatureRepository extends JpaRepository<WaybillSignatureEntity, UUID> {
    Optional<WaybillSignatureEntity> findByWaybillId(UUID waybillId);
}
