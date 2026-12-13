package com.restaurantmanager.core.hr.performance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ReviewEvaluationRepository extends JpaRepository<ReviewEvaluationEntity, UUID> {
    List<ReviewEvaluationEntity> findByReviewId(UUID reviewId);
    List<ReviewEvaluationEntity> findByReviewIdIn(Collection<UUID> reviewIds);
    List<ReviewEvaluationEntity> findByEvaluatorUserIdOrderByCreatedAtDesc(UUID userId);
    boolean existsByReviewIdAndEvaluatorUserIdAndKind(UUID reviewId, UUID userId, EvaluationKind kind);
}
