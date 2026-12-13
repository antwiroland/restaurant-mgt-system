package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReviewCriterionRepository extends JpaRepository<ReviewCriterionEntity, UUID> {
    List<ReviewCriterionEntity> findByTemplateIdOrderBySortOrderAsc(UUID templateId);
    List<ReviewCriterionEntity> findByTemplateIdIn(Collection<UUID> templateIds);
    void deleteByTemplateId(UUID templateId);
}
