package com.restaurantmanager.core.hr.performance;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** A reusable set of weighted criteria and a rating scale. */
@Entity
@Table(name = "hr_review_templates")
public class ReviewTemplateEntity {
    @Id private UUID id;
    @Column(nullable = false, length = 120) private String name;
    @Column(length = 1000) private String description;
    @Column(name = "scale_min", nullable = false) private int scaleMin = 1;
    @Column(name = "scale_max", nullable = false) private int scaleMax = 5;
    @Column(nullable = false) private boolean active = true;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    @PrePersist void prePersist() { if (id == null) id = UUID.randomUUID(); createdAt = updatedAt = Instant.now(); }
    @PreUpdate void preUpdate() { updatedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public int getScaleMin() { return scaleMin; }
    public void setScaleMin(int scaleMin) { this.scaleMin = scaleMin; }
    public int getScaleMax() { return scaleMax; }
    public void setScaleMax(int scaleMax) { this.scaleMax = scaleMax; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
