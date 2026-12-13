package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<ReviewEntity, UUID> {
    List<ReviewEntity> findByCycleId(UUID cycleId);
    List<ReviewEntity> findByCycleIdIn(Collection<UUID> cycleIds);
    List<ReviewEntity> findByEmployeeIdOrderByCreatedAtDesc(UUID employeeId);
    boolean existsByCycleIdAndEmployeeId(UUID cycleId, UUID employeeId);
}
