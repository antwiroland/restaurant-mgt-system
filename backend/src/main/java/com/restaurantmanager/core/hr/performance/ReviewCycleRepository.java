package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReviewCycleRepository extends JpaRepository<ReviewCycleEntity, UUID> {
    List<ReviewCycleEntity> findAllByOrderByPeriodEndDescCreatedAtDesc();
    boolean existsByTemplateId(UUID templateId);
}
