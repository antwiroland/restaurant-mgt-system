package com.restaurantmanager.core.store.waybill;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WaybillRepository extends JpaRepository<WaybillEntity, UUID> {
    Optional<WaybillEntity> findByRequestKey(String requestKey);

    List<WaybillEntity> findByRequisitionIdOrderByIssuedAtAsc(UUID requisitionId);

    List<WaybillEntity> findAllByOrderByIssuedAtDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WaybillEntity w where w.id = :id")
    Optional<WaybillEntity> lockById(UUID id);
}
