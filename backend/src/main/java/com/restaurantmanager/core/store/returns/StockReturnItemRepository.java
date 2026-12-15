package com.restaurantmanager.core.store.returns;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface StockReturnItemRepository extends JpaRepository<StockReturnItemEntity, UUID> {
    List<StockReturnItemEntity> findByObligationIdIn(Collection<UUID> obligationIds);

    List<StockReturnItemEntity> findByWaybillItemIdIn(Collection<UUID> waybillItemIds);

    List<StockReturnItemEntity> findByStockReturn_IdIn(Collection<UUID> returnIds);
}
