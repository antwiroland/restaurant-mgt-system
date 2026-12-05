package com.restaurantmanager.core.store.waybill;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WaybillItemRepository extends JpaRepository<WaybillItemEntity, UUID> {
    List<WaybillItemEntity> findByWaybill_IdIn(Collection<UUID> waybillIds);
}
