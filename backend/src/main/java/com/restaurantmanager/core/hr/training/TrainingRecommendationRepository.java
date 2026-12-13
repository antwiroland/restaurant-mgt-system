package com.restaurantmanager.core.hr.training;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TrainingRecommendationRepository extends JpaRepository<TrainingRecommendationEntity, UUID> {
    List<TrainingRecommendationEntity> findByStatusOrderByCreatedAtDesc(RecommendationStatus status);
    List<TrainingRecommendationEntity> findByReviewId(UUID reviewId);
    List<TrainingRecommendationEntity> findByEmployeeIdOrderByCreatedAtDesc(UUID employeeId);
    boolean existsByEvaluationId(UUID evaluationId);
}
