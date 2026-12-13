package com.restaurantmanager.core.hr.payroll.disbursement;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PayoutEventRepository extends JpaRepository<PayoutEventEntity, UUID> {
    List<PayoutEventEntity> findByItemIdInOrderByCreatedAtAsc(Collection<UUID> itemIds);

    boolean existsByProviderEventId(String providerEventId);

    java.util.Optional<PayoutEventEntity> findFirstByReference(String reference);
}
