package com.restaurantmanager.core.order.draft;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PosDraftRepository extends JpaRepository<PosDraftEntity, UUID> {
    List<PosDraftEntity> findByBranchIdOrderByUpdatedAtDesc(UUID branchId);

    List<PosDraftEntity> findByBranchIdIsNullOrderByUpdatedAtDesc();

    List<PosDraftEntity> findAllByOrderByUpdatedAtDesc();

    long countByBranchId(UUID branchId);

    long countByBranchIdIsNull();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from PosDraftEntity d where d.id = :id")
    Optional<PosDraftEntity> lockById(@Param("id") UUID id);
}
