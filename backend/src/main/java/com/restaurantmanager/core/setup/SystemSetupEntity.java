package com.restaurantmanager.core.setup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** The single row that records whether the first administrator has been created. */
@Entity
@Table(name = "system_setup")
public class SystemSetupEntity {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "recovery_count", nullable = false)
    private int recoveryCount;

    @Column(name = "last_recovered_at")
    private Instant lastRecoveredAt;

    public Integer getId() { return id; }
    public Instant getCompletedAt() { return completedAt; }
    public void setCompletedAt(Instant completedAt) { this.completedAt = completedAt; }
    public UUID getCompletedBy() { return completedBy; }
    public void setCompletedBy(UUID completedBy) { this.completedBy = completedBy; }
    public int getRecoveryCount() { return recoveryCount; }
    public void setRecoveryCount(int recoveryCount) { this.recoveryCount = recoveryCount; }
    public Instant getLastRecoveredAt() { return lastRecoveredAt; }
    public void setLastRecoveredAt(Instant lastRecoveredAt) { this.lastRecoveredAt = lastRecoveredAt; }
}
