package com.restaurantmanager.core.store.ledger;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import com.restaurantmanager.core.store.returns.WriteOffRepository;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Opening balances, adjustments, wastage and quarantine release: stock changes that are not issues or returns. */
@Service
public class StockService {
    private final StockLedgerService ledger;
    private final CatalogService catalog;
    private final StoreLocationService locations;
    private final DocumentNumberService numbers;
    private final WriteOffRepository writeOffRepository;
    private final StoreAuditService audit;

    public StockService(StockLedgerService ledger, CatalogService catalog, StoreLocationService locations,
                        DocumentNumberService numbers, WriteOffRepository writeOffRepository, StoreAuditService audit) {
        this.ledger = ledger;
        this.catalog = catalog;
        this.locations = locations;
        this.numbers = numbers;
        this.writeOffRepository = writeOffRepository;
        this.audit = audit;
    }

    /**
     * The stock an item starts with in a store. Only for an item that has never moved there: after that, changes are
     * adjustments with a reason. {@code unitCost} is per entered unit (per carton when counting cartons).
     */
    @Transactional
    public MovementResult opening(StoreAccess access, OpeningRequest request) {
        access.require(StorePermission.STOCK_OPENING);
        StoreEntity store = activeOperableStore(access, request.storeId());
        StoreItemEntity item = activeItem(request.itemId());
        BigDecimal base = catalog.toBase(item, request.unitId(), request.quantity(), "Opening quantity");
        if (base.signum() <= 0) {
            throw new ApiException(400, "Opening quantity must be greater than zero");
        }
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, List.of(item.getId()), true);
        if (ledger.hasHistory(store.getId(), item.getId())) {
            throw new ApiException(409, item.getName() + " already has stock history in " + store.getName()
                    + ". Record an adjustment with a reason instead");
        }
        BigDecimal unitCost = perBaseUnit(item, request.unitId(), request.quantity(), base, request.unitCost());
        if (unitCost != null && item.getCostPrice() == null) {
            item.setCostPrice(unitCost);
        }
        String ref = numbers.next(DocumentType.ADJUSTMENT);
        StoreMovementEntity movement = ledger.post(store, locked.get(item.getId()), StockState.AVAILABLE, base,
                unitCost != null ? unitCost : item.getCostPrice(),
                new StockLedgerService.Posting(MovementType.OPENING_BALANCE, "OPENING", null, ref, null,
                        Texts.trimToNull(request.note()) == null ? "Opening balance" : request.note(), access.userId()));
        log(access, AuditAction.STORE_STOCK_ADJUSTED, movement, store, item, "opening balance");
        return MovementResult.from(movement, ref);
    }

    /**
     * A correction (STOCK_ADJUSTMENT, signed) or a loss (WASTAGE, always out). Give either {@code quantity} or the
     * {@code countedQuantity} found on the shelf. A reason is always required.
     */
    @Transactional
    public MovementResult adjust(StoreAccess access, AdjustmentRequest request) {
        access.require(StorePermission.STOCK_ADJUST);
        if (request.type() != MovementType.STOCK_ADJUSTMENT && request.type() != MovementType.WASTAGE) {
            throw new ApiException(400, "Choose STOCK_ADJUSTMENT or WASTAGE");
        }
        String reason = Texts.required(request.reason(), "A reason");
        StoreEntity store = activeOperableStore(access, request.storeId());
        StoreItemEntity item = catalog.item(request.itemId());
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, List.of(item.getId()), true);
        StoreBalanceEntity balance = locked.get(item.getId());
        BigDecimal change;
        if (request.countedQuantity() != null) {
            if (request.type() == MovementType.WASTAGE) {
                throw new ApiException(400, "Record wastage as the quantity lost, not a count");
            }
            BigDecimal counted = request.unitId() == null || request.unitId().equals(item.getBaseUnit().getId())
                    ? Quantities.nonNegative(request.countedQuantity(), item.getBaseUnit(), "Counted quantity")
                    : request.countedQuantity().signum() == 0 ? BigDecimal.ZERO
                    : catalog.toBase(item, request.unitId(), request.countedQuantity(), "Counted quantity");
            change = counted.subtract(balance.getAvailable());
            if (change.signum() == 0) {
                throw new ApiException(400, "The count matches the books: nothing to adjust");
            }
        } else {
            change = catalog.toBase(item, request.unitId(), request.quantity(), "Quantity");
            if (request.type() == MovementType.WASTAGE) {
                change = change.abs().negate();
            }
        }
        String ref = numbers.next(DocumentType.ADJUSTMENT);
        StoreMovementEntity movement = ledger.post(store, balance, StockState.AVAILABLE, change, item.getCostPrice(),
                new StockLedgerService.Posting(request.type(), "ADJUSTMENT", null, ref, null, reason, access.userId()));
        log(access, AuditAction.STORE_STOCK_ADJUSTED, movement, store, item, request.type() == MovementType.WASTAGE ? "wastage" : "adjustment");
        return MovementResult.from(movement, ref);
    }

    /** Damaged returns that a manager inspected and found usable go back to available stock. */
    @Transactional
    public MovementResult releaseQuarantine(StoreAccess access, QuarantineReleaseRequest request) {
        access.require(StorePermission.QUARANTINE_REVIEW);
        StoreEntity store = activeOperableStore(access, request.storeId());
        StoreItemEntity item = catalog.item(request.itemId());
        BigDecimal quantity = Quantities.positive(request.quantity(), item.getBaseUnit(), "Quantity");
        String reason = Texts.required(request.reason(), "A reason");
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, List.of(item.getId()), false);
        StoreBalanceEntity balance = locked.get(item.getId());
        BigDecimal pending = writeOffRepository.pendingForQuarantine(store.getId(), item.getId());
        BigDecimal free = balance == null ? BigDecimal.ZERO : balance.getQuarantine().subtract(pending);
        if (quantity.compareTo(free) > 0) {
            throw new ApiException(409, "Only " + Quantities.plain(free) + " " + item.getBaseUnit().getCode() + " of " + item.getName()
                    + " in quarantine can be released" + (pending.signum() > 0 ? " (" + Quantities.plain(pending) + " is awaiting write-off approval)" : ""));
        }
        String ref = numbers.next(DocumentType.ADJUSTMENT);
        List<StoreMovementEntity> moves = ledger.shift(store, balance, StockState.QUARANTINE, StockState.AVAILABLE, quantity,
                item.getCostPrice(), new StockLedgerService.Posting(MovementType.QUARANTINE_RELEASE, "QUARANTINE", null, ref, null,
                        reason, access.userId()));
        log(access, AuditAction.STORE_STOCK_ADJUSTED, moves.get(1), store, item, "quarantine release");
        return MovementResult.from(moves.get(1), ref);
    }

    private StoreEntity activeOperableStore(StoreAccess access, UUID storeId) {
        StoreEntity store = locations.visibleStore(access, storeId);
        access.assertOperate(store);
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        return store;
    }

    private StoreItemEntity activeItem(UUID itemId) {
        StoreItemEntity item = catalog.item(itemId);
        if (!item.isActive()) {
            throw new ApiException(400, item.getName() + " is inactive");
        }
        return item;
    }

    private static BigDecimal perBaseUnit(StoreItemEntity item, UUID unitId, BigDecimal entered, BigDecimal base, BigDecimal costPerEnteredUnit) {
        if (costPerEnteredUnit == null) {
            return null;
        }
        if (costPerEnteredUnit.signum() < 0) {
            throw new ApiException(400, "Unit cost cannot be negative");
        }
        if (unitId == null || unitId.equals(item.getBaseUnit().getId())) {
            return costPerEnteredUnit.setScale(4, RoundingMode.HALF_UP);
        }
        // total cost / base quantity
        return costPerEnteredUnit.multiply(entered).divide(base, 4, RoundingMode.HALF_UP);
    }

    private void log(StoreAccess access, AuditAction action, StoreMovementEntity m, StoreEntity store, StoreItemEntity item, String what) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("what", what);
        meta.put("store", store.getCode());
        meta.put("sku", item.getSku());
        meta.put("quantity", m.getQuantity().toPlainString());
        meta.put("balanceAfter", m.getResultingBalance().toPlainString());
        meta.put("reference", m.getReferenceNo());
        if (m.getReason() != null) meta.put("reason", m.getReason());
        audit.log(access.userId(), action, "StoreMovement", m.getId(), meta);
    }

    // ------------------------------------------------------------ DTOs

    public record OpeningRequest(@NotNull UUID storeId, @NotNull UUID itemId, @NotNull BigDecimal quantity, UUID unitId,
                                 @DecimalMin("0") BigDecimal unitCost, @Size(max = 500) String note) {}

    public record AdjustmentRequest(@NotNull UUID storeId, @NotNull UUID itemId, @NotNull MovementType type,
                                    BigDecimal quantity, BigDecimal countedQuantity, UUID unitId,
                                    @Size(max = 500) String reason) {}

    public record QuarantineReleaseRequest(@NotNull UUID storeId, @NotNull UUID itemId, @NotNull BigDecimal quantity,
                                           @Size(max = 500) String reason) {}

    public record MovementResult(UUID movementId, String reference, MovementType type, BigDecimal quantity,
                                 BigDecimal previousBalance, BigDecimal resultingBalance) {
        static MovementResult from(StoreMovementEntity m, String ref) {
            return new MovementResult(m.getId(), ref, m.getMovementType(), m.getQuantity(), m.getPreviousBalance(), m.getResultingBalance());
        }
    }
}
