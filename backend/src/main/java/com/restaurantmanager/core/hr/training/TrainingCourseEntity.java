package com.restaurantmanager.core.hr.training;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "hr_training_courses")
public class TrainingCourseEntity {
    @Id private UUID id;
    @Column(nullable = false, length = 160) private String title;
    @Column(columnDefinition = "TEXT") private String description;
    @Column(length = 60) private String category;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) private CourseDelivery delivery = CourseDelivery.INTERNAL;
    @Column(length = 160) private String provider;
    @Column(length = 160) private String trainer;
    @Column(length = 255) private String location;
    @Column(name = "start_date") private LocalDate startDate;
    @Column(name = "end_date") private LocalDate endDate;
    @Column(name = "duration_hours", nullable = false, precision = 7, scale = 2) private BigDecimal durationHours = BigDecimal.ZERO;
    @Column(name = "cost_per_participant", nullable = false, precision = 12, scale = 2) private BigDecimal costPerParticipant = BigDecimal.ZERO;
    @Column(name = "max_participants") private Integer maxParticipants;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 12) private CourseStatus status = CourseStatus.PLANNED;
    @Column(columnDefinition = "TEXT") private String prerequisites;
    @Column(name = "prerequisite_course_id") private UUID prerequisiteCourseId;
    @Column(name = "certificate_valid_months") private Integer certificateValidMonths;
    @Column(name = "branch_id") private UUID branchId;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public CourseDelivery getDelivery() { return delivery; }
    public void setDelivery(CourseDelivery delivery) { this.delivery = delivery; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getTrainer() { return trainer; }
    public void setTrainer(String trainer) { this.trainer = trainer; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public BigDecimal getDurationHours() { return durationHours; }
    public void setDurationHours(BigDecimal durationHours) { this.durationHours = durationHours; }
    public BigDecimal getCostPerParticipant() { return costPerParticipant; }
    public void setCostPerParticipant(BigDecimal costPerParticipant) { this.costPerParticipant = costPerParticipant; }
    public Integer getMaxParticipants() { return maxParticipants; }
    public void setMaxParticipants(Integer maxParticipants) { this.maxParticipants = maxParticipants; }
    public CourseStatus getStatus() { return status; }
    public void setStatus(CourseStatus status) { this.status = status; }
    public String getPrerequisites() { return prerequisites; }
    public void setPrerequisites(String prerequisites) { this.prerequisites = prerequisites; }
    public UUID getPrerequisiteCourseId() { return prerequisiteCourseId; }
    public void setPrerequisiteCourseId(UUID prerequisiteCourseId) { this.prerequisiteCourseId = prerequisiteCourseId; }
    public Integer getCertificateValidMonths() { return certificateValidMonths; }
    public void setCertificateValidMonths(Integer certificateValidMonths) { this.certificateValidMonths = certificateValidMonths; }
    public UUID getBranchId() { return branchId; }
    public void setBranchId(UUID branchId) { this.branchId = branchId; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
}
