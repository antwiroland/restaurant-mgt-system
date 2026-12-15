package com.restaurantmanager.core.store.ledger;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.ledger.StockQueryService.StockStatus;
import com.restaurantmanager.core.store.location.StoreEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Store-room low-stock alerts. When an item's available stock in a store drops to its reorder level (or minimum
 * level, whichever is higher) or runs out, one alert goes out on {@code /topic/store.alerts} once the change commits.
 * It does not repeat until the stock has gone back above the level. Kitchen-shelf alerts stay with the kitchen stock
 * ({@code /topic/inventory.alerts}).
 */
@Component
public class StoreStockAlerts {
    public static final String TOPIC = "/topic/store.alerts";
    private static final Logger log = LoggerFactory.getLogger(StoreStockAlerts.class);

    private final SimpMessagingTemplate messagingTemplate;
    private final BranchRepository branchRepository;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public StoreStockAlerts(SimpMessagingTemplate messagingTemplate, BranchRepository branchRepository,
                            com.restaurantmanager.core.settings.SettingsService settings) {
        this.messagingTemplate = messagingTemplate;
        this.branchRepository = branchRepository;
        this.settings = settings;
    }

    private com.restaurantmanager.core.store.common.StoreNotifier notifier;

    @org.springframework.beans.factory.annotation.Autowired
    void setNotifier(com.restaurantmanager.core.store.common.StoreNotifier notifier) {
        this.notifier = notifier;
    }

    public record StoreLowStockAlert(UUID storeItemId, String sku, String name, String unit, BigDecimal available,
                                     BigDecimal threshold, boolean out, UUID storeId, String storeName, UUID branchId,
                                     String branchName) {}

    /** Called by the ledger after the available quantity of a locked balance changed; flips the alert flag. */
    void check(StoreEntity store, StoreBalanceEntity balance, StoreItemEntity item) {
        if (item == null) return;
        StockStatus status = StockQueryService.status(balance.getAvailable(), item);
        boolean low = item.isActive() && store.isActive() && status != StockStatus.OK;
        if (low && !balance.isLowStockAlerted()) {
            balance.setLowStockAlerted(true);
            BigDecimal threshold = item.getReorderLevel().max(item.getMinLevel());
            String branchName = store.getBranchId() == null ? null
                    : branchRepository.findById(store.getBranchId()).map(BranchEntity::getName).orElse(null);
            StoreLowStockAlert alert = new StoreLowStockAlert(item.getId(), item.getSku(), item.getName(),
                    item.getBaseUnit().getCode(), balance.getAvailable(), threshold, status == StockStatus.OUT,
                    store.getId(), store.getName(), store.getBranchId(), branchName);
            // Settings > Notifications can switch the on-screen low-stock alerts off; the flag still flips so it alerts once.
            if (settings.notifications().push(com.restaurantmanager.core.settings.NotificationCategory.INVENTORY)) {
                afterCommit(() -> messagingTemplate.convertAndSend(TOPIC, alert));
            }
            // and a lasting notification for the people who restock this store (the pop-up above is gone once dismissed)
            if (notifier != null) {
                notifier.stockLow(store, item.getId(), item.getName(), item.getSku(), balance.getAvailable().stripTrailingZeros().toPlainString(),
                        item.getBaseUnit().getCode(), status == StockStatus.OUT);
            }
        } else if (!low && balance.isLowStockAlerted()) {
            balance.setLowStockAlerted(false);
        }
    }

    private static void afterCommit(Runnable send) {
        Runnable safe = () -> {
            try {
                send.run();
            } catch (RuntimeException e) {
                // An alert that cannot be delivered must never undo or fail the stock change.
                log.warn("Could not send store low-stock alert: {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    safe.run();
                }
            });
        } else {
            safe.run();
        }
    }
}
