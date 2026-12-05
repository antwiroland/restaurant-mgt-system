package com.restaurantmanager.core.store.ledger;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoreBalanceRepository extends JpaRepository<StoreBalanceEntity, UUID> {
    /** Locked for update, always in item order so two transactions lock rows in the same order (no deadlock). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from StoreBalanceEntity b where b.storeId = :storeId and b.itemId in :itemIds order by b.itemId")
    List<StoreBalanceEntity> lockAll(UUID storeId, Collection<UUID> itemIds);

    Optional<StoreBalanceEntity> findByStoreIdAndItemId(UUID storeId, UUID itemId);

    List<StoreBalanceEntity> findByItemId(UUID itemId);

    List<StoreBalanceEntity> findByStoreIdIn(Collection<UUID> storeIds);

    boolean existsByStoreIdAndItemId(UUID storeId, UUID itemId);
}
