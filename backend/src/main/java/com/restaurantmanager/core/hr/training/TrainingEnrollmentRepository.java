package com.restaurantmanager.core.hr.training;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrainingEnrollmentRepository extends JpaRepository<TrainingEnrollmentEntity, UUID> {
    List<TrainingEnrollmentEntity> findByCourseId(UUID courseId);
    List<TrainingEnrollmentEntity> findByEmployeeIdOrderByCreatedAtDesc(UUID employeeId);
    Optional<TrainingEnrollmentEntity> findByCourseIdAndEmployeeId(UUID courseId, UUID employeeId);
    List<TrainingEnrollmentEntity> findByCourseIdIn(Collection<UUID> courseIds);
    long countByCourseIdAndStatusIn(UUID courseId, Collection<EnrollmentStatus> statuses);
    boolean existsByCourseIdAndEmployeeIdAndStatus(UUID courseId, UUID employeeId, EnrollmentStatus status);
}
