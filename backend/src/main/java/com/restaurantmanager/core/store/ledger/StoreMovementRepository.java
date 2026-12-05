package com.restaurantmanager.core.store.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface StoreMovementRepository extends JpaRepository<StoreMovementEntity, UUID>, JpaSpecificationExecutor<StoreMovementEntity> {
    boolean existsByStoreIdAndItemId(UUID storeId, UUID itemId);

    boolean existsByItemId(UUID itemId);

    List<StoreMovementEntity> findByReferenceTypeAndReferenceIdOrderByCreatedAtAsc(String referenceType, UUID referenceId);

    Page<StoreMovementEntity> findAllByOrderByCreatedAtDesc(Pageable pageable);

    /** Sum of the ledger for one store, item and state: must always equal the balance. */
    @Query("select coalesce(sum(m.quantity), 0) from StoreMovementEntity m where m.storeId = :storeId and m.itemId = :itemId and m.stockState = :state")
    BigDecimal ledgerTotal(UUID storeId, UUID itemId, StockState state);
}
