package com.restaurantmanager.core.store.requisition;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequisitionRepository extends JpaRepository<RequisitionEntity, UUID> {
    boolean existsByStoreIdAndStatusIn(UUID storeId, Collection<RequisitionStatus> statuses);

    List<RequisitionEntity> findAllByOrderByCreatedAtDesc();

    List<RequisitionEntity> findByStatusIn(Collection<RequisitionStatus> statuses);

    /** Locked for issuing: two storekeepers cannot issue the same requisition at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RequisitionEntity r where r.id = :id")
    Optional<RequisitionEntity> lockById(UUID id);
}
