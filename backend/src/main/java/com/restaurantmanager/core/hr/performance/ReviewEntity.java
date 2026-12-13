package com.restaurantmanager.core.hr.performance;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One employee's review in a cycle. */
@Entity
@Table(name = "hr_reviews")
public class ReviewEntity {
    @Id private UUID id;
    @Column(name = "cycle_id", nullable = false) private UUID cycleId;
    @Column(name = "employee_id", nullable = false) private UUID employeeId;
    @Column(name = "branch_id") private UUID branchId;
    @Column(name = "department_id") private UUID departmentId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private ReviewStatus status = ReviewStatus.PENDING;
    @Column(name = "overall_score", precision = 5, scale = 2) private BigDecimal overallScore;
    @Column(name = "rating_label", length = 40) private String ratingLabel;
    @Column(columnDefinition = "TEXT") private String recommendations;
    @Column(name = "development_objectives", columnDefinition = "TEXT") private String developmentObjectives;
    @Column(name = "hr_comments", columnDefinition = "TEXT") private String hrComments;
    @Column(name = "finalized_by") private UUID finalizedBy;
    @Column(name = "finalized_at") private Instant finalizedAt;
    @Column(name = "released_by") private UUID releasedBy;
    @Column(name = "released_at") private Instant releasedAt;
    @Version private long version;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getCycleId() { return cycleId; }
    public void setCycleId(UUID cycleId) { this.cycleId = cycleId; }
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID employeeId) { this.employeeId = employeeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getDepartmentId() { return departmentId; }
    public void setDepartmentId(UUID departmentId) { this.departmentId = departmentId; }
    public ReviewStatus getStatus() { return status; }
    public void setStatus(ReviewStatus status) { this.status = status; }
    public BigDecimal getOverallScore() { return overallScore; }
    public void setOverallScore(BigDecimal overallScore) { this.overallScore = overallScore; }
    public String getRatingLabel() { return ratingLabel; }
    public void setRatingLabel(String ratingLabel) { this.ratingLabel = ratingLabel; }
    public String getRecommendations() { return recommendations; }
    public void setRecommendations(String recommendations) { this.recommendations = recommendations; }
    public String getDevelopmentObjectives() { return developmentObjectives; }
    public void setDevelopmentObjectives(String developmentObjectives) { this.developmentObjectives = developmentObjectives; }
    public String getHrComments() { return hrComments; }
    public void setHrComments(String hrComments) { this.hrComments = hrComments; }
    public UUID getFinalizedBy() { return finalizedBy; }
    public void setFinalizedBy(UUID finalizedBy) { this.finalizedBy = finalizedBy; }
    public Instant getFinalizedAt() { return finalizedAt; }
    public void setFinalizedAt(Instant finalizedAt) { this.finalizedAt = finalizedAt; }
    public UUID getReleasedBy() { return releasedBy; }
    public void setReleasedBy(UUID releasedBy) { this.releasedBy = releasedBy; }
    public Instant getReleasedAt() { return releasedAt; }
    public void setReleasedAt(Instant releasedAt) { this.releasedAt = releasedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
