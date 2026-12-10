package com.restaurantmanager.core.store.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** An inventory item. Stock and every store document count it in its base (issue) unit. */
@Entity
@Table(name = "store_items")
public class StoreItemEntity {
    @Id
    private UUID id;

    @Column(nullable = false, length = 40)
    private String sku;

    @Column(length = 64)
    private String barcode;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 1000)
    private String description;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private StoreCategoryEntity category;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "subcategory_id")
    private StoreCategoryEntity subcategory;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "base_unit_id", nullable = false)
    private StoreUnitEntity baseUnit;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "purchase_unit_id")
    private StoreUnitEntity purchaseUnit;

    /** Cost per base unit. */
    @Column(name = "cost_price", precision = 14, scale = 4)
    private BigDecimal costPrice;

    @Column(name = "min_level", nullable = false, precision = 14, scale = 3)
    private BigDecimal minLevel = BigDecimal.ZERO;

    @Column(name = "max_level", precision = 14, scale = 3)
    private BigDecimal maxLevel;

    @Column(name = "reorder_level", nullable = false, precision = 14, scale = 3)
    private BigDecimal reorderLevel = BigDecimal.ZERO;

    @Column(name = "preferred_supplier", length = 160)
    private String preferredSupplier;

    @Column(name = "storage_location", length = 160)
    private String storageLocation;

    @Column(name = "batch_tracked", nullable = false)
    private boolean batchTracked;

    @Column(name = "expiry_tracked", nullable = false)
    private boolean expiryTracked;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IssueClassification classification = IssueClassification.NON_RETURNABLE;

    /** Days a returnable item may stay out; null = the store setting's default. */
    @Column(name = "default_return_days")
    private Integer defaultReturnDays;

    /** The kitchen ingredient this item supplies, if any (for joining POS consumption up later). */
    @Column(name = "ingredient_id")
    private UUID ingredientId;

    /** Ingredient units one base unit of this item makes, for supplying the kitchen (1 crate -> 24 bottles). */
    @Column(name = "ingredient_factor", nullable = false, precision = 14, scale = 6)
    private BigDecimal ingredientFactor = BigDecimal.ONE;

    @Column(nullable = false)
    private boolean active = true;

    @Version
    private long version;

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
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public String getBarcode() { return barcode; }
    public void setBarcode(String barcode) { this.barcode = barcode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public StoreCategoryEntity getCategory() { return category; }
    public void setCategory(StoreCategoryEntity category) { this.category = category; }
    public StoreCategoryEntity getSubcategory() { return subcategory; }
    public void setSubcategory(StoreCategoryEntity subcategory) { this.subcategory = subcategory; }
    public StoreUnitEntity getBaseUnit() { return baseUnit; }
    public void setBaseUnit(StoreUnitEntity baseUnit) { this.baseUnit = baseUnit; }
    public StoreUnitEntity getPurchaseUnit() { return purchaseUnit; }
    public void setPurchaseUnit(StoreUnitEntity purchaseUnit) { this.purchaseUnit = purchaseUnit; }
    public BigDecimal getCostPrice() { return costPrice; }
    public void setCostPrice(BigDecimal costPrice) { this.costPrice = costPrice; }
    public BigDecimal getMinLevel() { return minLevel; }
    public void setMinLevel(BigDecimal minLevel) { this.minLevel = minLevel; }
    public BigDecimal getMaxLevel() { return maxLevel; }
    public void setMaxLevel(BigDecimal maxLevel) { this.maxLevel = maxLevel; }
    public BigDecimal getReorderLevel() { return reorderLevel; }
    public void setReorderLevel(BigDecimal reorderLevel) { this.reorderLevel = reorderLevel; }
    public String getPreferredSupplier() { return preferredSupplier; }
    public void setPreferredSupplier(String preferredSupplier) { this.preferredSupplier = preferredSupplier; }
    public String getStorageLocation() { return storageLocation; }
    public void setStorageLocation(String storageLocation) { this.storageLocation = storageLocation; }
    public boolean isBatchTracked() { return batchTracked; }
    public void setBatchTracked(boolean batchTracked) { this.batchTracked = batchTracked; }
    public boolean isExpiryTracked() { return expiryTracked; }
    public void setExpiryTracked(boolean expiryTracked) { this.expiryTracked = expiryTracked; }
    public IssueClassification getClassification() { return classification; }
    public void setClassification(IssueClassification classification) { this.classification = classification; }
    public Integer getDefaultReturnDays() { return defaultReturnDays; }
    public void setDefaultReturnDays(Integer defaultReturnDays) { this.defaultReturnDays = defaultReturnDays; }
    public UUID getIngredientId() { return ingredientId; }
    public void setIngredientId(UUID ingredientId) { this.ingredientId = ingredientId; }
    public BigDecimal getIngredientFactor() { return ingredientFactor; }
    public void setIngredientFactor(BigDecimal ingredientFactor) { this.ingredientFactor = ingredientFactor; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
