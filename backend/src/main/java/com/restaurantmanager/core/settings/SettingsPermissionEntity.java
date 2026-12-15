package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A Settings permission granted to a user ("settings.&lt;section&gt;.view" or ".manage"). */
@Entity
@Table(name = "settings_user_permissions")
@IdClass(SettingsPermissionEntity.Key.class)
public class SettingsPermissionEntity {
    @Id
    @Column(name = "user_id")
    private UUID userId;
    @Id
    @Column(name = "permission", length = 60)
    private String permission;
    @Column(name = "granted_by")
    private UUID grantedBy;
    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt = Instant.now();

    protected SettingsPermissionEntity() {
    }

    public SettingsPermissionEntity(UUID userId, String permission, UUID grantedBy) {
        this.userId = userId;
        this.permission = permission;
        this.grantedBy = grantedBy;
    }

    public UUID getUserId() { return userId; }
    public String getPermission() { return permission; }
    public UUID getGrantedBy() { return grantedBy; }
    public Instant getGrantedAt() { return grantedAt; }

    public static class Key implements Serializable {
        private UUID userId;
        private String permission;

        public Key() {
        }

        public Key(UUID userId, String permission) {
            this.userId = userId;
            this.permission = permission;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(userId, k.userId) && Objects.equals(permission, k.permission);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, permission);
        }
    }
}
