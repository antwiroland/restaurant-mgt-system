package com.restaurantmanager.core.hr.performance;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A review period that uses one template. DRAFT (set up) → OPEN (evaluators can work) → CLOSED. */
@Entity
@Table(name = "hr_review_cycles")
public class ReviewCycleEntity {
    @Id private UUID id;
    @Column(nullable = false, length = 160) private String name;
    @Column(name = "template_id", nullable = false) private UUID templateId;
    @Column(name = "period_start", nullable = false) private LocalDate periodStart;
    @Column(name = "period_end", nullable = false) private LocalDate periodEnd;
    @Column(name = "self_due") private LocalDate selfDue;
    @Column(name = "review_due", nullable = false) private LocalDate reviewDue;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private CycleStatus status = CycleStatus.DRAFT;
    @Column(name = "self_assessment", nullable = false) private boolean selfAssessment = true;
    @Column(name = "peer_reviews", nullable = false) private boolean peerReviews;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "opened_at") private Instant openedAt;
    @Column(name = "closed_at") private Instant closedAt;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public UUID getTemplateId() { return templateId; }
    public void setTemplateId(UUID templateId) { this.templateId = templateId; }
    public LocalDate getPeriodStart() { return periodStart; }
    public void setPeriodStart(LocalDate periodStart) { this.periodStart = periodStart; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public void setPeriodEnd(LocalDate periodEnd) { this.periodEnd = periodEnd; }
    public LocalDate getSelfDue() { return selfDue; }
    public void setSelfDue(LocalDate selfDue) { this.selfDue = selfDue; }
    public LocalDate getReviewDue() { return reviewDue; }
    public void setReviewDue(LocalDate reviewDue) { this.reviewDue = reviewDue; }
    public CycleStatus getStatus() { return status; }
    public void setStatus(CycleStatus status) { this.status = status; }
    public boolean isSelfAssessment() { return selfAssessment; }
    public void setSelfAssessment(boolean selfAssessment) { this.selfAssessment = selfAssessment; }
    public boolean isPeerReviews() { return peerReviews; }
    public void setPeerReviews(boolean peerReviews) { this.peerReviews = peerReviews; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getOpenedAt() { return openedAt; }
    public void setOpenedAt(Instant openedAt) { this.openedAt = openedAt; }
    public Instant getClosedAt() { return closedAt; }
    public void setClosedAt(Instant closedAt) { this.closedAt = closedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
