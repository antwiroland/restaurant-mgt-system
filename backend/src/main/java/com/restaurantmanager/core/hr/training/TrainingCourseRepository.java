package com.restaurantmanager.core.hr.training;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TrainingCourseRepository extends JpaRepository<TrainingCourseEntity, UUID> {
    List<TrainingCourseEntity> findAllByOrderByStartDateDescTitleAsc();
}
