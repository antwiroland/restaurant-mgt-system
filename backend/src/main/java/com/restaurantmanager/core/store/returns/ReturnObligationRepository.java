package com.restaurantmanager.core.store.returns;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReturnObligationRepository extends JpaRepository<ReturnObligationEntity, UUID> {
    List<ReturnObligationEntity> findByWaybillIdIn(Collection<UUID> waybillIds);

    List<ReturnObligationEntity> findByWaybillId(UUID waybillId);

    List<ReturnObligationEntity> findByStatusIn(Collection<ObligationStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ReturnObligationEntity o where o.id in :ids order by o.id")
    List<ReturnObligationEntity> lockAll(Collection<UUID> ids);
}
