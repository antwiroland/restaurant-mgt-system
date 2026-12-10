package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.promotion.DiscountType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import com.restaurantmanager.core.order.OrderChannel;

@Entity
@Table(name = "promo_codes")
public class PromoCodeEntity {
    @Id
    private UUID id;

    @Column(nullable = false, unique = true, length = 30)
    private String code;

    @Column(length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", nullable = false, length = 20)
    private DiscountType discountType;

    @Column(name = "discount_value", nullable = false, precision = 10, scale = 2)
    private BigDecimal discountValue;

    @Column(name = "min_order_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal minOrderAmount;

    @Column(name = "max_discount", precision = 10, scale = 2)
    private BigDecimal maxDiscount;

    @Column(name = "expiry_date")
    private Instant expiryDate;

    @Column(name = "usage_limit")
    private Integer usageLimit;

    @Column(name = "usage_count", nullable = false)
    private int usageCount;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "starts_at")
    private Instant startsAt;

    @Column(name = "per_customer_limit")
    private Integer perCustomerLimit;

    /** Comma-separated {@link OrderChannel} names; null means every channel. */
    @Column(name = "channels", length = 40)
    private String channels;

    @Column(name = "customer_specific", nullable = false)
    private boolean customerSpecific;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @ElementCollection
    @CollectionTable(name = "promo_code_branches", joinColumns = @JoinColumn(name = "promo_code_id"))
    @Column(name = "branch_id", nullable = false)
    private Set<UUID> branchIds = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "promo_code_menu_items", joinColumns = @JoinColumn(name = "promo_code_id"))
    @Column(name = "menu_item_id", nullable = false)
    private Set<UUID> menuItemIds = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "promo_code_categories", joinColumns = @JoinColumn(name = "promo_code_id"))
    @Column(name = "category_id", nullable = false)
    private Set<UUID> categoryIds = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "promo_code_customers", joinColumns = @JoinColumn(name = "promo_code_id"))
    @Column(name = "user_id", nullable = false)
    private Set<UUID> customerUserIds = new HashSet<>();

    @PrePersist
    @PreUpdate
    public void normalize() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (code != null) {
            code = code.trim().toUpperCase(Locale.ROOT);
        }
        if (minOrderAmount == null) {
            minOrderAmount = BigDecimal.ZERO;
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        updatedAt = Instant.now();
    }

    /** True when the discount only covers some order lines (by dish or category). */
    public boolean itemScoped() {
        return !menuItemIds.isEmpty() || !categoryIds.isEmpty();
    }

    public Set<OrderChannel> channelSet() {
        if (channels == null || channels.isBlank()) {
            return EnumSet.allOf(OrderChannel.class);
        }
        Set<OrderChannel> set = EnumSet.noneOf(OrderChannel.class);
        for (String part : channels.split(",")) {
            if (!part.isBlank()) {
                set.add(OrderChannel.valueOf(part.trim()));
            }
        }
        return set;
    }

    /** Null or empty, or every channel, clears the restriction. */
    public void setChannelSet(Set<OrderChannel> set) {
        if (set == null || set.isEmpty() || set.containsAll(EnumSet.allOf(OrderChannel.class))) {
            this.channels = null;
        } else {
            this.channels = set.stream().sorted().map(Enum::name).collect(Collectors.joining(","));
        }
    }

    public String getChannels() { return channels; }
    public Instant getStartsAt() { return startsAt; }
    public void setStartsAt(Instant startsAt) { this.startsAt = startsAt; }
    public Integer getPerCustomerLimit() { return perCustomerLimit; }
    public void setPerCustomerLimit(Integer perCustomerLimit) { this.perCustomerLimit = perCustomerLimit; }
    public boolean isCustomerSpecific() { return customerSpecific; }
    public void setCustomerSpecific(boolean customerSpecific) { this.customerSpecific = customerSpecific; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Set<UUID> getBranchIds() { return branchIds; }
    public Set<UUID> getMenuItemIds() { return menuItemIds; }
    public Set<UUID> getCategoryIds() { return categoryIds; }
    public Set<UUID> getCustomerUserIds() { return customerUserIds; }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public DiscountType getDiscountType() {
        return discountType;
    }

    public void setDiscountType(DiscountType discountType) {
        this.discountType = discountType;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public void setDiscountValue(BigDecimal discountValue) {
        this.discountValue = discountValue;
    }

    public BigDecimal getMinOrderAmount() {
        return minOrderAmount;
    }

    public void setMinOrderAmount(BigDecimal minOrderAmount) {
        this.minOrderAmount = minOrderAmount;
    }

    public BigDecimal getMaxDiscount() {
        return maxDiscount;
    }

    public void setMaxDiscount(BigDecimal maxDiscount) {
        this.maxDiscount = maxDiscount;
    }

    public Instant getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(Instant expiryDate) {
        this.expiryDate = expiryDate;
    }

    public Integer getUsageLimit() {
        return usageLimit;
    }

    public void setUsageLimit(Integer usageLimit) {
        this.usageLimit = usageLimit;
    }

    public int getUsageCount() {
        return usageCount;
    }

    public void setUsageCount(int usageCount) {
        this.usageCount = usageCount;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
