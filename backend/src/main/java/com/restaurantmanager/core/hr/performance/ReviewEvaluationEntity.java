package com.restaurantmanager.core.hr.performance;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One evaluator's assessment of a review (manager, self, supervisor or peer). */
@Entity
@Table(name = "hr_review_evaluations")
public class ReviewEvaluationEntity {
    @Id private UUID id;
    @Column(name = "review_id", nullable = false) private UUID reviewId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private EvaluationKind kind;
    @Column(name = "evaluator_user_id", nullable = false) private UUID evaluatorUserId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private EvaluationStatus status = EvaluationStatus.PENDING;
    @Column(name = "due_date") private LocalDate dueDate;
    @Column(name = "weighted_score", precision = 5, scale = 2) private BigDecimal weightedScore;
    @Column(columnDefinition = "TEXT") private String strengths;
    @Column(columnDefinition = "TEXT") private String improvements;
    @Column(name = "goals_achieved", columnDefinition = "TEXT") private String goalsAchieved;
    @Column(columnDefinition = "TEXT") private String challenges;
    @Column(name = "training_recommendations", columnDefinition = "TEXT") private String trainingRecommendations;
    @Column(columnDefinition = "TEXT") private String comments;
    @Column(name = "submitted_at") private Instant submittedAt;
    @Version private long version;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getReviewId() { return reviewId; }
    public void setReviewId(UUID reviewId) { this.reviewId = reviewId; }
    public EvaluationKind getKind() { return kind; }
    public void setKind(EvaluationKind kind) { this.kind = kind; }
    public UUID getEvaluatorUserId() { return evaluatorUserId; }
    public void setEvaluatorUserId(UUID evaluatorUserId) { this.evaluatorUserId = evaluatorUserId; }
    public EvaluationStatus getStatus() { return status; }
    public void setStatus(EvaluationStatus status) { this.status = status; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public BigDecimal getWeightedScore() { return weightedScore; }
    public void setWeightedScore(BigDecimal weightedScore) { this.weightedScore = weightedScore; }
    public String getStrengths() { return strengths; }
    public void setStrengths(String strengths) { this.strengths = strengths; }
    public String getImprovements() { return improvements; }
    public void setImprovements(String improvements) { this.improvements = improvements; }
    public String getGoalsAchieved() { return goalsAchieved; }
    public void setGoalsAchieved(String goalsAchieved) { this.goalsAchieved = goalsAchieved; }
    public String getChallenges() { return challenges; }
    public void setChallenges(String challenges) { this.challenges = challenges; }
    public String getTrainingRecommendations() { return trainingRecommendations; }
    public void setTrainingRecommendations(String trainingRecommendations) { this.trainingRecommendations = trainingRecommendations; }
    public String getComments() { return comments; }
    public void setComments(String comments) { this.comments = comments; }
    public Instant getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(Instant submittedAt) { this.submittedAt = submittedAt; }
    public long getVersion() { return version; }
}
