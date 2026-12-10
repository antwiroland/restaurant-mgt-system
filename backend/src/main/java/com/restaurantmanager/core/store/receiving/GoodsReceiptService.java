package com.restaurantmanager.core.store.receiving;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.catalog.StoreUnitEntity;
import com.restaurantmanager.core.store.catalog.StoreUnitRepository;
import com.restaurantmanager.core.store.common.DocumentNumberService;
import com.restaurantmanager.core.store.common.DocumentType;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.MovementType;
import com.restaurantmanager.core.store.ledger.StockLedgerService;
import com.restaurantmanager.core.store.ledger.StockState;
import com.restaurantmanager.core.store.ledger.StoreBalanceEntity;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Goods received notes: the only way purchased stock enters a store (after its opening balance). Each line adds to
 * the store's available stock as a GOODS_RECEIVED movement, and the item's cost becomes the weighted average of the
 * stock already held (in every store) and the delivery. That cost then follows the item onto waybills and, for items
 * linked to a kitchen ingredient, into kitchen stock and food cost.
 */
@Service
public class GoodsReceiptService {
    private final GoodsReceiptRepository receiptRepository;
    private final StoreItemRepository itemRepository;
    private final StoreUnitRepository unitRepository;
    private final StoreBalanceRepository balanceRepository;
    private final CatalogService catalog;
    private final StoreLocationService locations;
    private final StockLedgerService ledger;
    private final DocumentNumberService numbers;
    private final StoreLookups lookups;
    private final StoreAuditService audit;
    private final ZoneId zone;

    public GoodsReceiptService(GoodsReceiptRepository receiptRepository, StoreItemRepository itemRepository,
                               StoreUnitRepository unitRepository, StoreBalanceRepository balanceRepository,
                               CatalogService catalog, StoreLocationService locations, StockLedgerService ledger,
                               DocumentNumberService numbers, StoreLookups lookups, StoreAuditService audit,
                               @Value("${app.timezone:Africa/Accra}") String timezone) {
        this.receiptRepository = receiptRepository;
        this.itemRepository = itemRepository;
        this.unitRepository = unitRepository;
        this.balanceRepository = balanceRepository;
        this.catalog = catalog;
        this.locations = locations;
        this.ledger = ledger;
        this.numbers = numbers;
        this.lookups = lookups;
        this.audit = audit;
        this.zone = ZoneId.of(timezone);
    }

    @Transactional
    public ReceiptView receive(StoreAccess access, ReceiptRequest request) {
        access.require(StorePermission.STOCK_RECEIVE);
        String key = request.requestKey().trim();
        var earlier = receiptRepository.findByRequestKey(key);
        if (earlier.isPresent()) {
            return view(earlier.get());
        }
        StoreEntity store = locations.visibleStore(access, request.storeId());
        access.assertOperate(store);
        if (!store.isActive()) {
            throw new ApiException(400, store.getName() + " is closed");
        }
        String supplier = Texts.required(request.supplier(), "The supplier");
        Set<UUID> itemIds = new HashSet<>();
        for (ReceiptLine line : request.lines()) {
            if (!itemIds.add(line.itemId())) {
                throw new ApiException(400, "Each item may appear once on a goods received note");
            }
        }
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        if (items.size() != itemIds.size()) {
            throw new ApiException(404, "Item not found");
        }
        Map<UUID, StoreBalanceEntity> locked = ledger.lock(store, itemIds, true);
        var again = receiptRepository.findByRequestKey(key);
        if (again.isPresent()) {
            return view(again.get());
        }

        GoodsReceiptEntity receipt = new GoodsReceiptEntity();
        receipt.setReceiptNo(numbers.next(DocumentType.GOODS_RECEIPT));
        receipt.setStoreId(store.getId());
        receipt.setBranchId(store.getBranchId());
        receipt.setSupplier(supplier);
        receipt.setSupplierReference(Texts.trimToNull(request.supplierReference()));
        receipt.setNotes(Texts.trimToNull(request.notes()));
        receipt.setReceivedBy(access.userId());
        receipt.setReceivedAt(Instant.now());
        receipt.setRequestKey(key);

        BigDecimal total = BigDecimal.ZERO;
        int lineNo = 0;
        for (ReceiptLine line : request.lines()) {
            StoreItemEntity item = items.get(line.itemId());
            if (!item.isActive()) {
                throw new ApiException(400, item.getName() + " is inactive");
            }
            UUID unitId = line.unitId() == null ? item.getBaseUnit().getId() : line.unitId();
            BigDecimal base = catalog.toBase(item, unitId, line.quantity(), item.getName() + " quantity");
            if (base.signum() <= 0) {
                throw new ApiException(400, "Quantities must be greater than zero");
            }
            BigDecimal lineValue = line.unitCost().multiply(line.quantity()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal costBase = line.unitCost().multiply(line.quantity()).divide(base, 4, RoundingMode.HALF_UP);

            // Weighted average over everything already held (every store, every state) plus this delivery.
            BigDecimal onHand = balanceRepository.findByItemId(item.getId()).stream()
                    .map(b -> b.getAvailable().add(b.getQuarantine()).add(b.getOnLoan()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal oldCost = item.getCostPrice();
            BigDecimal newCost = oldCost == null || onHand.signum() <= 0 ? costBase
                    : oldCost.multiply(onHand).add(costBase.multiply(base)).divide(onHand.add(base), 4, RoundingMode.HALF_UP);
            item.setCostPrice(newCost);
            itemRepository.save(item);

            ledger.post(store, locked.get(item.getId()), StockState.AVAILABLE, base, costBase,
                    new StockLedgerService.Posting(MovementType.GOODS_RECEIVED, "GOODS_RECEIPT", null, receipt.getReceiptNo(), null,
                            "From " + supplier + (receipt.getSupplierReference() == null ? "" : " (" + receipt.getSupplierReference() + ")"),
                            access.userId()));

            GoodsReceiptItemEntity row = new GoodsReceiptItemEntity();
            row.setLineNo(++lineNo);
            row.setItemId(item.getId());
            row.setUnitId(unitId);
            row.setQuantity(line.quantity());
            row.setQuantityBase(base);
            row.setUnitCost(line.unitCost().setScale(4, RoundingMode.HALF_UP));
            row.setUnitCostBase(costBase);
            row.setLineValue(lineValue);
            receipt.addItem(row);
            total = total.add(lineValue);
        }
        receipt.setTotalValue(total);
        GoodsReceiptEntity saved = receiptRepository.saveAndFlush(receipt);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("receipt", saved.getReceiptNo());
        meta.put("store", store.getName());
        meta.put("supplier", supplier);
        meta.put("lines", saved.getItems().size());
        meta.put("totalValue", total);
        audit.log(access.userId(), AuditAction.STORE_GOODS_RECEIVED, "StoreGoodsReceipt", saved.getId(), meta);
        return view(saved);
    }

    @Transactional(readOnly = true)
    public PageResult<ReceiptView> list(StoreAccess access, ReceiptFilter f, Integer page, Integer size) {
        return PageResult.of(all(access, f), page, size);
    }

    @Transactional(readOnly = true)
    public List<ReceiptView> all(StoreAccess access, ReceiptFilter f) {
        requireView(access);
        String q = f.q() == null ? null : f.q().trim().toLowerCase();
        return receiptRepository.findAllByOrderByReceivedAtDesc().stream()
                .filter(r -> access.canSeeBranch(r.getBranchId()))
                .filter(r -> f.branchId() == null || f.branchId().equals(r.getBranchId()))
                .filter(r -> f.storeId() == null || f.storeId().equals(r.getStoreId()))
                .filter(r -> f.from() == null || !r.getReceivedAt().atZone(zone).toLocalDate().isBefore(f.from()))
                .filter(r -> f.to() == null || !r.getReceivedAt().atZone(zone).toLocalDate().isAfter(f.to()))
                .filter(r -> q == null || q.isEmpty() || r.getReceiptNo().toLowerCase().contains(q)
                        || Texts.containsIgnoreCase(r.getSupplier(), q) || Texts.containsIgnoreCase(r.getSupplierReference(), q))
                .map(this::view)
                .toList();
    }

    @Transactional(readOnly = true)
    public ReceiptView get(StoreAccess access, UUID id) {
        requireView(access);
        GoodsReceiptEntity r = receiptRepository.findById(id).orElseThrow(() -> new ApiException(404, "Goods received note not found"));
        if (!access.canSeeBranch(r.getBranchId())) {
            throw new ApiException(404, "Goods received note not found");
        }
        return view(r);
    }

    private static void requireView(StoreAccess access) {
        if (!access.has(StorePermission.VIEW) && !access.has(StorePermission.STOCK_RECEIVE)
                && !access.has(StorePermission.REPORTS_VIEW) && !access.has(StorePermission.AUDIT_VIEW)) {
            throw new ApiException(403, "You do not have access to goods received notes");
        }
    }

    ReceiptView view(GoodsReceiptEntity r) {
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(r.getItems().stream().map(GoodsReceiptItemEntity::getItemId).toList())
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, StoreUnitEntity> units = unitRepository.findAllById(r.getItems().stream().map(GoodsReceiptItemEntity::getUnitId).toList())
                .stream().collect(Collectors.toMap(StoreUnitEntity::getId, Function.identity()));
        StoreEntity store = locations.store(r.getStoreId());
        List<ReceiptLineView> lines = r.getItems().stream().map(i -> {
            StoreItemEntity item = items.get(i.getItemId());
            StoreUnitEntity unit = units.get(i.getUnitId());
            return new ReceiptLineView(i.getLineNo(), i.getItemId(), item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    unit == null ? null : unit.getCode(), i.getQuantity(), i.getQuantityBase(),
                    item == null ? null : item.getBaseUnit().getCode(), i.getUnitCost(), i.getUnitCostBase(), i.getLineValue(),
                    item != null && item.getIngredientId() != null);
        }).toList();
        return new ReceiptView(r.getId(), r.getReceiptNo(), r.getStoreId(), store.getName(), r.getBranchId(),
                r.getBranchId() == null ? null : lookups.branchNames().get(r.getBranchId()), r.getSupplier(), r.getSupplierReference(),
                r.getNotes(), r.getTotalValue(), r.getReceivedBy(), lookups.userNames(List.of(r.getReceivedBy())).get(r.getReceivedBy()),
                r.getReceivedAt(), lines);
    }

    public record ReceiptLine(@NotNull UUID itemId, UUID unitId,
                              @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal quantity,
                              @NotNull @DecimalMin("0") BigDecimal unitCost) {}

    public record ReceiptRequest(@NotBlank @Size(max = 80) String requestKey,
                                 @NotNull UUID storeId,
                                 @NotBlank @Size(max = 160) String supplier,
                                 @Size(max = 80) String supplierReference,
                                 @Size(max = 1000) String notes,
                                 @NotEmpty @Size(max = 200) List<@Valid ReceiptLine> lines) {}

    public record ReceiptFilter(UUID branchId, UUID storeId, LocalDate from, LocalDate to, String q) {}

    public record ReceiptLineView(int lineNo, UUID itemId, String sku, String itemName, String unitCode, BigDecimal quantity,
                                  BigDecimal quantityBase, String baseUnitCode, BigDecimal unitCost, BigDecimal unitCostBase,
                                  BigDecimal lineValue, boolean suppliesKitchen) {}

    public record ReceiptView(UUID id, String number, UUID storeId, String storeName, UUID branchId, String branchName,
                              String supplier, String supplierReference, String notes, BigDecimal totalValue,
                              UUID receivedById, String receivedByName, Instant receivedAt, List<ReceiptLineView> lines) {}
}
