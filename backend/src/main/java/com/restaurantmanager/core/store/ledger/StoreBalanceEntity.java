package com.restaurantmanager.core.store.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One item's stock in one store, in base units. Changed only by {@link StockLedgerService}, always under a row lock and
 * always together with a ledger movement, so the movements for a store, item and state add up to the balance.
 */
@Entity
@Table(name = "store_balances", uniqueConstraints = @UniqueConstraint(columnNames = {"store_id", "item_id"}))
public class StoreBalanceEntity {
    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal available = BigDecimal.ZERO;

    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal quarantine = BigDecimal.ZERO;

    @Column(name = "on_loan", nullable = false, precision = 14, scale = 3)
    private BigDecimal onLoan = BigDecimal.ZERO;

    /** Set when a low-stock alert went out for this balance; cleared once it is above the reorder level again. */
    @Column(name = "low_stock_alerted", nullable = false)
    private boolean lowStockAlerted;

    @Version
    private long version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void prePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        updatedAt = Instant.now();
    }

    @PreUpdate
    void preUpdate() {
        updatedAt = Instant.now();
    }

    public BigDecimal get(StockState state) {
        return switch (state) {
            case AVAILABLE -> available;
            case QUARANTINE -> quarantine;
            case ON_LOAN -> onLoan;
        };
    }

    void set(StockState state, BigDecimal value) {
        switch (state) {
            case AVAILABLE -> available = value;
            case QUARANTINE -> quarantine = value;
            case ON_LOAN -> onLoan = value;
        }
    }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getItemId() { return itemId; }
    public void setItemId(UUID itemId) { this.itemId = itemId; }
    public BigDecimal getAvailable() { return available; }
    public BigDecimal getQuarantine() { return quarantine; }
    public BigDecimal getOnLoan() { return onLoan; }
    public Instant getUpdatedAt() { return updatedAt; }
    public boolean isLowStockAlerted() { return lowStockAlerted; }
    public void setLowStockAlerted(boolean lowStockAlerted) { this.lowStockAlerted = lowStockAlerted; }
}
