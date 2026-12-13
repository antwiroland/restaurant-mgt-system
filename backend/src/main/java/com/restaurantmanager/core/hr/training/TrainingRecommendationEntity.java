package com.restaurantmanager.core.hr.training;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** A training need raised by a performance review, until HR assigns a course or dismisses it. */
@Entity
@Table(name = "hr_training_recommendations")
public class TrainingRecommendationEntity {
    @Id private UUID id;
    @Column(name = "review_id", nullable = false) private UUID reviewId;
    @Column(name = "evaluation_id") private UUID evaluationId;
    @Column(name = "employee_id", nullable = false) private UUID employeeId;
    @Column(name = "branch_id") private UUID branchId;
    @Column(nullable = false, columnDefinition = "TEXT") private String text;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private RecommendationStatus status = RecommendationStatus.OPEN;
    @Column(name = "course_id") private UUID courseId;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "resolved_by") private UUID resolvedBy;
    @Column(name = "resolved_at") private Instant resolvedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getReviewId() { return reviewId; }
    public void setReviewId(UUID reviewId) { this.reviewId = reviewId; }
    public UUID getEvaluationId() { return evaluationId; }
    public void setEvaluationId(UUID evaluationId) { this.evaluationId = evaluationId; }
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID employeeId) { this.employeeId = employeeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public RecommendationStatus getStatus() { return status; }
    public void setStatus(RecommendationStatus status) { this.status = status; }
    public UUID getCourseId() { return courseId; }
    public void setCourseId(UUID courseId) { this.courseId = courseId; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public UUID getResolvedBy() { return resolvedBy; }
    public void setResolvedBy(UUID resolvedBy) { this.resolvedBy = resolvedBy; }
    public Instant getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(Instant resolvedAt) { this.resolvedAt = resolvedAt; }
}
