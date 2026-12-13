package com.restaurantmanager.core.hr.payroll.disbursement;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayoutItemRepository extends JpaRepository<PayoutItemEntity, UUID> {
    List<PayoutItemEntity> findByBatchIdOrderByCreatedAtAsc(UUID batchId);

    List<PayoutItemEntity> findByPayslipIdIn(Collection<UUID> payslipIds);

    Optional<PayoutItemEntity> findByReference(String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from PayoutItemEntity i where i.id = :id")
    Optional<PayoutItemEntity> lockById(@Param("id") UUID id);

    /** Payments in flight whose status was last checked before {@code before} (reconciliation). */
    @Query("select i from PayoutItemEntity i where i.status = :status and (i.lastCheckedAt is null or i.lastCheckedAt < :before)")
    List<PayoutItemEntity> findStale(@Param("status") PayoutItemStatus status, @Param("before") Instant before);
}
