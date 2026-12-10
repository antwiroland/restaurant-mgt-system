package com.restaurantmanager.core.store.returns;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface WriteOffRepository extends JpaRepository<WriteOffEntity, UUID> {
    List<WriteOffEntity> findAllByOrderByRequestedAtDesc();

    List<WriteOffEntity> findByObligationIdIn(java.util.Collection<UUID> obligationIds);

    /** Quantity of an obligation already reported and waiting for approval (cannot be returned or reported again). */
    @Query("select coalesce(sum(w.quantity), 0) from WriteOffEntity w where w.obligationId = :obligationId and w.status = com.restaurantmanager.core.store.returns.WriteOffStatus.PENDING_APPROVAL")
    BigDecimal pendingForObligation(UUID obligationId);

    @Query("select coalesce(sum(w.quantity), 0) from WriteOffEntity w where w.source = com.restaurantmanager.core.store.returns.WriteOffSource.QUARANTINE and w.storeId = :storeId and w.itemId = :itemId and w.status = com.restaurantmanager.core.store.returns.WriteOffStatus.PENDING_APPROVAL")
    BigDecimal pendingForQuarantine(UUID storeId, UUID itemId);
}
