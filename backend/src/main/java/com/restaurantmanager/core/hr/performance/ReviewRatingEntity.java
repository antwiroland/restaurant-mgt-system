package com.restaurantmanager.core.hr.performance;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "hr_review_ratings")
@IdClass(ReviewRatingEntity.Key.class)
public class ReviewRatingEntity {
    @Id @Column(name = "evaluation_id") private UUID evaluationId;
    @Id @Column(name = "criterion_id") private UUID criterionId;
    @Column(nullable = false) private int rating;
    @Column(length = 1000) private String comment;

    public ReviewRatingEntity() {}

    public ReviewRatingEntity(UUID evaluationId, UUID criterionId, int rating, String comment) {
        this.evaluationId = evaluationId;
        this.criterionId = criterionId;
        this.rating = rating;
        this.comment = comment;
    }

    public UUID getEvaluationId() { return evaluationId; }
    public UUID getCriterionId() { return criterionId; }
    public int getRating() { return rating; }
    public String getComment() { return comment; }

    public static class Key implements Serializable {
        private UUID evaluationId;
        private UUID criterionId;
        public Key() {}
        public Key(UUID evaluationId, UUID criterionId) { this.evaluationId = evaluationId; this.criterionId = criterionId; }
        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(evaluationId, k.evaluationId) && Objects.equals(criterionId, k.criterionId);
        }
        @Override public int hashCode() { return Objects.hash(evaluationId, criterionId); }
    }
}
