package com.restaurantmanager.core.kitchen;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A kitchen permission granted to one user on top of their role's defaults. */
@Entity
@Table(name = "kitchen_user_permissions")
@IdClass(KitchenUserPermissionEntity.Key.class)
public class KitchenUserPermissionEntity {
    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "permission", length = 50)
    private KitchenPermission permission;

    @Column(name = "granted_by")
    private UUID grantedBy;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    protected KitchenUserPermissionEntity() {
    }

    public KitchenUserPermissionEntity(UUID userId, KitchenPermission permission, UUID grantedBy) {
        this.userId = userId;
        this.permission = permission;
        this.grantedBy = grantedBy;
    }

    @PrePersist
    void prePersist() {
        if (grantedAt == null) {
            grantedAt = Instant.now();
        }
    }

    public UUID getUserId() { return userId; }
    public KitchenPermission getPermission() { return permission; }
    public UUID getGrantedBy() { return grantedBy; }
    public Instant getGrantedAt() { return grantedAt; }

    public static class Key implements Serializable {
        private UUID userId;
        private KitchenPermission permission;

        public Key() {
        }

        public Key(UUID userId, KitchenPermission permission) {
            this.userId = userId;
            this.permission = permission;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(userId, k.userId) && permission == k.permission;
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, permission);
        }
    }
}
