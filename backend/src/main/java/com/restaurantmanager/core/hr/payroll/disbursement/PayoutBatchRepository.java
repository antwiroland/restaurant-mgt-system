package com.restaurantmanager.core.hr.payroll.disbursement;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayoutBatchRepository extends JpaRepository<PayoutBatchEntity, UUID> {
    List<PayoutBatchEntity> findByRunIdOrderByCreatedAtDesc(UUID runId);

    List<PayoutBatchEntity> findAllByOrderByCreatedAtDesc();

    List<PayoutBatchEntity> findByStatusIn(Collection<PayoutBatchStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from PayoutBatchEntity b where b.id = :id")
    Optional<PayoutBatchEntity> lockById(@Param("id") UUID id);

    long countByBatchNumberStartingWith(String prefix);
}
