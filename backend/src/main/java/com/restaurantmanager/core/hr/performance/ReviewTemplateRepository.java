package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReviewTemplateRepository extends JpaRepository<ReviewTemplateEntity, UUID> {
    List<ReviewTemplateEntity> findAllByOrderByNameAsc();
}
