package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ReviewRatingRepository extends JpaRepository<ReviewRatingEntity, ReviewRatingEntity.Key> {
    List<ReviewRatingEntity> findByEvaluationId(java.util.UUID evaluationId);
    List<ReviewRatingEntity> findByEvaluationIdIn(Collection<java.util.UUID> evaluationIds);
    void deleteByEvaluationId(java.util.UUID evaluationId);
}
