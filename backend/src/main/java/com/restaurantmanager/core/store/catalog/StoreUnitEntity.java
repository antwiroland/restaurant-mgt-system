package com.restaurantmanager.core.store.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "store_units")
public class StoreUnitEntity {
    @Id
    private UUID id;

    @Column(nullable = false, length = 12)
    private String code;

    @Column(nullable = false, length = 60)
    private String name;

    /** Kilograms and litres may be counted in fractions; bottles and pieces may not. */
    @Column(name = "allows_decimal", nullable = false)
    private boolean allowsDecimal;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public boolean isAllowsDecimal() { return allowsDecimal; }
    public void setAllowsDecimal(boolean allowsDecimal) { this.allowsDecimal = allowsDecimal; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
