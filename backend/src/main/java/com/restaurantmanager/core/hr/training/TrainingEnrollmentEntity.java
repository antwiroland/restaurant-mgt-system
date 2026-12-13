package com.restaurantmanager.core.hr.training;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "hr_training_enrollments")
public class TrainingEnrollmentEntity {
    @Id private UUID id;
    @Column(name = "course_id", nullable = false) private UUID courseId;
    @Column(name = "employee_id", nullable = false) private UUID employeeId;
    @Column(name = "branch_id") private UUID branchId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private EnrollmentStatus status;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private EnrollmentSource source;
    @Column(name = "recommendation_id") private UUID recommendationId;
    @Column(name = "request_reason", length = 1000) private String requestReason;
    @Column(name = "decided_by") private UUID decidedBy;
    @Column(name = "decided_at") private Instant decidedAt;
    @Column(name = "decision_note", length = 1000) private String decisionNote;
    @Column(name = "hours_attended", precision = 7, scale = 2) private BigDecimal hoursAttended;
    @Column(name = "completed_on") private LocalDate completedOn;
    @Column(name = "assessment_score", precision = 6, scale = 2) private BigDecimal assessmentScore;
    @Column(name = "result_note", length = 1000) private String resultNote;
    @Column(name = "certificate_document_id") private UUID certificateDocumentId;
    @Column(name = "certificate_expires_on") private LocalDate certificateExpiresOn;
    @Version private long version;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getCourseId() { return courseId; }
    public void setCourseId(UUID courseId) { this.courseId = courseId; }
    public UUID getEmployeeId() { return employeeId; }
    public void setEmployeeId(UUID employeeId) { this.employeeId = employeeId; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public EnrollmentStatus getStatus() { return status; }
    public void setStatus(EnrollmentStatus status) { this.status = status; }
    public EnrollmentSource getSource() { return source; }
    public void setSource(EnrollmentSource source) { this.source = source; }
    public UUID getRecommendationId() { return recommendationId; }
    public void setRecommendationId(UUID recommendationId) { this.recommendationId = recommendationId; }
    public String getRequestReason() { return requestReason; }
    public void setRequestReason(String requestReason) { this.requestReason = requestReason; }
    public UUID getDecidedBy() { return decidedBy; }
    public void setDecidedBy(UUID decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public String getDecisionNote() { return decisionNote; }
    public void setDecisionNote(String decisionNote) { this.decisionNote = decisionNote; }
    public BigDecimal getHoursAttended() { return hoursAttended; }
    public void setHoursAttended(BigDecimal hoursAttended) { this.hoursAttended = hoursAttended; }
    public LocalDate getCompletedOn() { return completedOn; }
    public void setCompletedOn(LocalDate completedOn) { this.completedOn = completedOn; }
    public BigDecimal getAssessmentScore() { return assessmentScore; }
    public void setAssessmentScore(BigDecimal assessmentScore) { this.assessmentScore = assessmentScore; }
    public String getResultNote() { return resultNote; }
    public void setResultNote(String resultNote) { this.resultNote = resultNote; }
    public UUID getCertificateDocumentId() { return certificateDocumentId; }
    public void setCertificateDocumentId(UUID certificateDocumentId) { this.certificateDocumentId = certificateDocumentId; }
    public LocalDate getCertificateExpiresOn() { return certificateExpiresOn; }
    public void setCertificateExpiresOn(LocalDate certificateExpiresOn) { this.certificateExpiresOn = certificateExpiresOn; }
    public long getVersion() { return version; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
