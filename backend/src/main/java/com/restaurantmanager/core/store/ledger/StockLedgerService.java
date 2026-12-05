package com.restaurantmanager.core.store.ledger;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.location.StoreEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/**
 * The only code that changes store stock. Callers lock the balances they will touch ({@link #lock}), then post
 * movements ({@link #post}); each posting updates one state of one balance and writes the matching ledger line with
 * the balance before and after, inside the caller's transaction. Stock never goes below zero.
 */
@Service
public class StockLedgerService {
    private final StoreBalanceRepository balanceRepository;
    private final StoreMovementRepository movementRepository;
    private final StoreItemRepository itemRepository;
    private final StoreStockAlerts alerts;

    public StockLedgerService(StoreBalanceRepository balanceRepository, StoreMovementRepository movementRepository,
                              StoreItemRepository itemRepository, StoreStockAlerts alerts) {
        this.balanceRepository = balanceRepository;
        this.movementRepository = movementRepository;
        this.itemRepository = itemRepository;
        this.alerts = alerts;
    }

    /** What a posting is for: its type, the document it belongs to, and who did it. */
    public record Posting(MovementType type, String referenceType, UUID referenceId, String referenceNo,
                          UUID departmentId, String reason, UUID actorId) {
        public Posting withType(MovementType other) {
            return new Posting(other, referenceType, referenceId, referenceNo, departmentId, reason, actorId);
        }
    }

    /**
     * Locks the balances of these items in this store (in item order), creating empty ones first when
     * {@code createMissing}. Without it, an item the store has never held is simply absent from the result.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, StoreBalanceEntity> lock(StoreEntity store, Collection<UUID> itemIds, boolean createMissing) {
        TreeSet<UUID> ids = new TreeSet<>(itemIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        if (createMissing) {
            for (UUID itemId : ids) {
                if (!balanceRepository.existsByStoreIdAndItemId(store.getId(), itemId)) {
                    StoreBalanceEntity row = new StoreBalanceEntity();
                    row.setStoreId(store.getId());
                    row.setItemId(itemId);
                    balanceRepository.saveAndFlush(row);
                }
            }
        }
        Map<UUID, StoreBalanceEntity> locked = new LinkedHashMap<>();
        for (StoreBalanceEntity row : balanceRepository.lockAll(store.getId(), ids)) {
            locked.put(row.getItemId(), row);
        }
        return locked;
    }

    /**
     * Moves {@code quantity} (signed, base units) into or out of one state of a locked balance and records it.
     * Refuses with 409 when the state would go below zero.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public StoreMovementEntity post(StoreEntity store, StoreBalanceEntity balance, StockState state, BigDecimal quantity,
                                    BigDecimal unitCost, Posting posting) {
        if (quantity == null || quantity.signum() == 0) {
            throw new IllegalArgumentException("A stock movement needs a non-zero quantity");
        }
        if (!balance.getStoreId().equals(store.getId())) {
            throw new IllegalArgumentException("Balance belongs to another store");
        }
        BigDecimal before = balance.get(state);
        BigDecimal after = before.add(quantity).setScale(Quantities.SCALE);
        if (after.signum() < 0) {
            StoreItemEntity item = itemRepository.findById(balance.getItemId()).orElse(null);
            String name = item == null ? "this item" : item.getName();
            String unit = item == null ? "" : " " + item.getBaseUnit().getCode();
            String where = switch (state) {
                case AVAILABLE -> "available in " + store.getName();
                case QUARANTINE -> "in quarantine at " + store.getName();
                case ON_LOAN -> "on loan from " + store.getName();
            };
            throw new ApiException(409, "Not enough " + name + " " + where + ": " + Quantities.plain(before) + unit
                    + " there, " + Quantities.plain(quantity.negate()) + unit + " needed");
        }
        balance.set(state, after);
        if (state == StockState.AVAILABLE) {
            alerts.check(store, balance, itemRepository.findById(balance.getItemId()).orElse(null));
        }
        balanceRepository.save(balance);

        StoreMovementEntity movement = new StoreMovementEntity();
        movement.setStoreId(store.getId());
        movement.setBranchId(store.getBranchId());
        movement.setItemId(balance.getItemId());
        movement.setMovementType(posting.type());
        movement.setStockState(state);
        movement.setQuantity(quantity.setScale(Quantities.SCALE));
        movement.setUnitCost(unitCost);
        movement.setPreviousBalance(before);
        movement.setResultingBalance(after);
        movement.setReferenceType(posting.referenceType());
        movement.setReferenceId(posting.referenceId());
        movement.setReferenceNo(posting.referenceNo());
        movement.setDepartmentId(posting.departmentId());
        movement.setReason(posting.reason() == null || posting.reason().isBlank() ? null : posting.reason().trim());
        movement.setActorUserId(posting.actorId());
        return movementRepository.save(movement);
    }

    /** Moves stock between two states of one balance (issue to loan, quarantine release...) as two ledger lines. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<StoreMovementEntity> shift(StoreEntity store, StoreBalanceEntity balance, StockState from, StockState to,
                                           BigDecimal quantity, BigDecimal unitCost, Posting posting) {
        StoreMovementEntity out = post(store, balance, from, quantity.negate(), unitCost, posting);
        StoreMovementEntity in = post(store, balance, to, quantity, unitCost, posting);
        return List.of(out, in);
    }

    /** Whether any stock has ever moved for this item in this store (an opening balance is only for a fresh start). */
    @Transactional(readOnly = true)
    public boolean hasHistory(UUID storeId, UUID itemId) {
        return movementRepository.existsByStoreIdAndItemId(storeId, itemId);
    }
}
