package com.restaurantmanager.core.store.ledger;

import com.restaurantmanager.core.inventory.IngredientEntity;
import com.restaurantmanager.core.inventory.IngredientRepository;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.store.catalog.CatalogService;
import com.restaurantmanager.core.store.catalog.CatalogService.ConversionView;
import com.restaurantmanager.core.store.catalog.CatalogService.UnitView;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.catalog.StoreItemUnitEntity;
import com.restaurantmanager.core.store.common.PageResult;
import com.restaurantmanager.core.store.common.StoreLookups;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreLocationService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Read side of stock: items with their stock in scope, balances per store, and the ledger. */
@Service
public class StockQueryService {
    private final StoreItemRepository itemRepository;
    private final StoreBalanceRepository balanceRepository;
    private final StoreMovementRepository movementRepository;
    private final StoreLocationService locations;
    private final CatalogService catalog;
    private final StoreLookups lookups;

    private final IngredientRepository ingredientRepository;

    public StockQueryService(StoreItemRepository itemRepository, StoreBalanceRepository balanceRepository,
                             StoreMovementRepository movementRepository, StoreLocationService locations,
                             CatalogService catalog, StoreLookups lookups, IngredientRepository ingredientRepository) {
        this.ingredientRepository = ingredientRepository;
        this.itemRepository = itemRepository;
        this.balanceRepository = balanceRepository;
        this.movementRepository = movementRepository;
        this.locations = locations;
        this.catalog = catalog;
        this.lookups = lookups;
    }

    public enum StockStatus { OK, LOW, OUT }

    public record ItemFilter(String q, UUID categoryId, IssueClassification classification, Boolean active,
                             StockStatus stock, UUID branchId, UUID storeId) {}

    @Transactional(readOnly = true)
    public PageResult<ItemView> items(StoreAccess access, ItemFilter filter, Integer page, Integer size) {
        List<StoreEntity> stores = locations.scope(access, filter.branchId(), filter.storeId(), true);
        Map<UUID, List<StoreBalanceEntity>> balances = balancesByItem(stores);
        String q = filter.q() == null ? null : filter.q().trim().toLowerCase();
        List<StoreItemEntity> items = itemRepository.findAllByOrderByNameAsc().stream()
                .filter(i -> q == null || q.isEmpty() || Texts.containsIgnoreCase(i.getName(), q) || Texts.containsIgnoreCase(i.getSku(), q)
                        || (i.getBarcode() != null && i.getBarcode().equalsIgnoreCase(q)))
                .filter(i -> filter.categoryId() == null || filter.categoryId().equals(i.getCategory().getId())
                        || (i.getSubcategory() != null && filter.categoryId().equals(i.getSubcategory().getId())))
                .filter(i -> filter.classification() == null || filter.classification() == i.getClassification())
                .filter(i -> filter.active() == null || filter.active() == i.isActive())
                .toList();
        Map<UUID, List<StoreItemUnitEntity>> units = catalog.unitsOf(items.stream().map(StoreItemEntity::getId).collect(Collectors.toSet()));
        List<ItemView> views = items.stream()
                .map(i -> itemView(i, units.getOrDefault(i.getId(), List.of()), balances.getOrDefault(i.getId(), List.of())))
                .filter(v -> filter.stock() == null || v.stockStatus() == filter.stock())
                .toList();
        return PageResult.of(views, page, size);
    }

    /** Active items for pickers; {@code available} is filled in for one store the user can see. */
    @Transactional(readOnly = true)
    public List<ItemOption> options(StoreAccess access, UUID storeId, String q) {
        Map<UUID, BigDecimal> available = new java.util.HashMap<>();
        if (storeId != null) {
            StoreEntity store = locations.visibleStore(access, storeId);
            balanceRepository.findByStoreIdIn(List.of(store.getId())).forEach(b -> available.put(b.getItemId(), b.getAvailable()));
        }
        String needle = q == null ? null : q.trim().toLowerCase();
        return itemRepository.findAllByOrderByNameAsc().stream()
                .filter(StoreItemEntity::isActive)
                .filter(i -> needle == null || needle.isEmpty() || i.getName().toLowerCase().contains(needle)
                        || i.getSku().toLowerCase().contains(needle) || (i.getBarcode() != null && i.getBarcode().equals(q.trim())))
                .map(i -> new ItemOption(i.getId(), i.getSku(), i.getName(), i.getCategory().getName(), i.getBaseUnit().getCode(),
                        i.getBaseUnit().isAllowsDecimal(), i.getClassification(), i.getDefaultReturnDays(),
                        storeId == null ? null : available.getOrDefault(i.getId(), BigDecimal.ZERO)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ItemDetail item(StoreAccess access, UUID itemId) {
        StoreItemEntity item = catalog.item(itemId);
        List<StoreEntity> stores = locations.scope(access, null, null, true);
        Map<UUID, List<StoreBalanceEntity>> balances = balancesByItem(stores);
        List<StoreBalanceEntity> rows = balances.getOrDefault(itemId, List.of());
        ItemView view = itemView(item, catalog.unitsOf(itemId), rows);
        Map<UUID, StoreEntity> byId = stores.stream().collect(Collectors.toMap(StoreEntity::getId, Function.identity()));
        Map<UUID, String> branches = lookups.branchNames();
        List<BalanceView> perStore = rows.stream()
                .map(b -> balanceView(b, byId.get(b.getStoreId()), item, branches))
                .sorted(Comparator.comparing(BalanceView::storeName))
                .toList();
        return new ItemDetail(view, perStore);
    }

    public record BalanceFilter(UUID branchId, UUID storeId, UUID categoryId, String q, StockStatus stock, boolean quarantineOnly) {}

    @Transactional(readOnly = true)
    public PageResult<BalanceView> balances(StoreAccess access, BalanceFilter filter, Integer page, Integer size) {
        return PageResult.of(allBalances(access, filter), page, size);
    }

    @Transactional(readOnly = true)
    public List<BalanceView> allBalances(StoreAccess access, BalanceFilter filter) {
        List<StoreEntity> stores = locations.scope(access, filter.branchId(), filter.storeId(), true);
        Map<UUID, StoreEntity> byId = stores.stream().collect(Collectors.toMap(StoreEntity::getId, Function.identity()));
        Map<UUID, StoreItemEntity> items = itemRepository.findAll().stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, String> branches = lookups.branchNames();
        String q = filter.q() == null ? null : filter.q().trim().toLowerCase();
        return balanceRepository.findByStoreIdIn(byId.keySet()).stream()
                .filter(b -> items.containsKey(b.getItemId()))
                .filter(b -> !filter.quarantineOnly() || b.getQuarantine().signum() > 0)
                .map(b -> balanceView(b, byId.get(b.getStoreId()), items.get(b.getItemId()), branches))
                .filter(v -> filter.categoryId() == null || filter.categoryId().equals(v.categoryId()))
                .filter(v -> q == null || q.isEmpty() || Texts.containsIgnoreCase(v.itemName(), q) || Texts.containsIgnoreCase(v.sku(), q))
                .filter(v -> filter.stock() == null || v.status() == filter.stock())
                .sorted(Comparator.comparing(BalanceView::itemName).thenComparing(BalanceView::storeName))
                .toList();
    }

    public record MovementFilter(UUID branchId, UUID storeId, UUID itemId, MovementType type, UUID departmentId,
                                 Instant from, Instant to, String reference) {}

    @Transactional(readOnly = true)
    public PageResult<MovementView> movements(StoreAccess access, MovementFilter filter, Integer page, Integer size) {
        int p = page == null ? 0 : Math.max(0, page);
        int s = size == null ? PageResult.DEFAULT_SIZE : Math.max(1, Math.min(size, PageResult.MAX_SIZE));
        Page<StoreMovementEntity> result = movementRepository.findAll(spec(access, filter),
                PageRequest.of(p, s, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new PageResult<>(movementViews(result.getContent()), p, s, result.getTotalElements());
    }

    /** Every movement matching the filter (reports), newest first. */
    @Transactional(readOnly = true)
    public List<MovementView> allMovements(StoreAccess access, MovementFilter filter) {
        return movementViews(movementRepository.findAll(spec(access, filter), Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    private Specification<StoreMovementEntity> spec(StoreAccess access, MovementFilter filter) {
        Set<UUID> storeIds = locations.scope(access, filter.branchId(), filter.storeId(), true).stream()
                .map(StoreEntity::getId).collect(Collectors.toSet());
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (storeIds.isEmpty()) {
                return cb.disjunction();
            }
            where.add(root.get("storeId").in(storeIds));
            if (filter.itemId() != null) where.add(cb.equal(root.get("itemId"), filter.itemId()));
            if (filter.type() != null) where.add(cb.equal(root.get("movementType"), filter.type()));
            if (filter.departmentId() != null) where.add(cb.equal(root.get("departmentId"), filter.departmentId()));
            if (filter.from() != null) where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from()));
            if (filter.to() != null) where.add(cb.lessThan(root.get("createdAt"), filter.to()));
            if (filter.reference() != null && !filter.reference().isBlank()) {
                where.add(cb.like(cb.lower(root.get("referenceNo")), "%" + filter.reference().trim().toLowerCase() + "%"));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }

    private List<MovementView> movementViews(List<StoreMovementEntity> rows) {
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(rows.stream().map(StoreMovementEntity::getItemId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        Map<UUID, String> storeNames = new HashMap<>();
        for (UUID id : rows.stream().map(StoreMovementEntity::getStoreId).collect(Collectors.toSet())) {
            storeNames.put(id, locations.store(id).getName());
        }
        Map<UUID, String> branches = lookups.branchNames();
        Map<UUID, String> departments = lookups.departmentNames();
        Set<UUID> actors = new HashSet<>();
        rows.forEach(r -> actors.add(r.getActorUserId()));
        Map<UUID, String> names = lookups.userNames(actors);
        return rows.stream().map(m -> {
            StoreItemEntity item = items.get(m.getItemId());
            return new MovementView(m.getId(), m.getCreatedAt(), m.getStoreId(), storeNames.get(m.getStoreId()), m.getBranchId(),
                    branches.get(m.getBranchId()), m.getItemId(), item == null ? null : item.getSku(), item == null ? null : item.getName(),
                    item == null ? null : item.getBaseUnit().getCode(), m.getMovementType(), m.getStockState(), m.getQuantity(),
                    m.getUnitCost(), m.getPreviousBalance(), m.getResultingBalance(), m.getReferenceType(), m.getReferenceId(),
                    m.getReferenceNo(), m.getDepartmentId(), departments.get(m.getDepartmentId()), m.getReason(),
                    m.getActorUserId(), names.get(m.getActorUserId()));
        }).toList();
    }

    private Map<UUID, List<StoreBalanceEntity>> balancesByItem(List<StoreEntity> stores) {
        if (stores.isEmpty()) return Map.of();
        return balanceRepository.findByStoreIdIn(stores.stream().map(StoreEntity::getId).toList()).stream()
                .collect(Collectors.groupingBy(StoreBalanceEntity::getItemId));
    }

    public static StockStatus status(BigDecimal available, StoreItemEntity item) {
        if (available.signum() <= 0) return StockStatus.OUT;
        BigDecimal threshold = item.getReorderLevel().max(item.getMinLevel());
        if (threshold.signum() > 0 && available.compareTo(threshold) <= 0) return StockStatus.LOW;
        return StockStatus.OK;
    }

    static BigDecimal value(BigDecimal quantity, BigDecimal unitCost) {
        if (unitCost == null) return BigDecimal.ZERO.setScale(2);
        return quantity.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);
    }

    ItemView itemView(StoreItemEntity i, List<StoreItemUnitEntity> units, List<StoreBalanceEntity> rows) {
        BigDecimal available = rows.stream().map(StoreBalanceEntity::getAvailable).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal quarantine = rows.stream().map(StoreBalanceEntity::getQuarantine).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal onLoan = rows.stream().map(StoreBalanceEntity::getOnLoan).reduce(BigDecimal.ZERO, BigDecimal::add);
        IngredientEntity ingredient = i.getIngredientId() == null ? null : ingredientRepository.findById(i.getIngredientId()).orElse(null);
        return new ItemView(i.getId(), i.getSku(), i.getBarcode(), i.getName(), i.getDescription(),
                i.getCategory().getId(), i.getCategory().getName(),
                i.getSubcategory() == null ? null : i.getSubcategory().getId(), i.getSubcategory() == null ? null : i.getSubcategory().getName(),
                UnitView.from(i.getBaseUnit()), UnitView.from(i.getPurchaseUnit()),
                units.stream().map(ConversionView::from).sorted(Comparator.comparing(ConversionView::code)).toList(),
                i.getCostPrice(), i.getMinLevel(), i.getMaxLevel(), i.getReorderLevel(), i.getPreferredSupplier(),
                i.getStorageLocation(), i.isBatchTracked(), i.isExpiryTracked(), i.getClassification(), i.getDefaultReturnDays(),
                i.getIngredientId(), ingredient == null ? null : ingredient.getName(), ingredient == null ? null : ingredient.getUnit(),
                i.getIngredientFactor(), i.isActive(), available, quarantine, onLoan, value(available.add(quarantine).add(onLoan), i.getCostPrice()),
                status(available, i), rows.size(), i.getVersion(), i.getUpdatedAt());
    }

    BalanceView balanceView(StoreBalanceEntity b, StoreEntity store, StoreItemEntity item, Map<UUID, String> branches) {
        return new BalanceView(b.getStoreId(), store == null ? null : store.getName(), store == null ? null : store.getBranchId(),
                store == null ? null : branches.get(store.getBranchId()), item.getId(), item.getSku(), item.getName(),
                item.getCategory().getId(), item.getCategory().getName(), item.getBaseUnit().getCode(), item.getClassification(),
                b.getAvailable(), b.getQuarantine(), b.getOnLoan(), item.getCostPrice(),
                value(b.getAvailable(), item.getCostPrice()), item.getReorderLevel(), status(b.getAvailable(), item), b.getUpdatedAt());
    }

    // ------------------------------------------------------------ DTOs

    /** {@code value} covers everything the restaurant owns of the item in scope: available, quarantined and on loan. */
    public record ItemView(UUID id, String sku, String barcode, String name, String description,
                           UUID categoryId, String categoryName, UUID subcategoryId, String subcategoryName,
                           UnitView baseUnit, UnitView purchaseUnit, List<ConversionView> conversions,
                           BigDecimal costPrice, BigDecimal minLevel, BigDecimal maxLevel, BigDecimal reorderLevel,
                           String preferredSupplier, String storageLocation, boolean batchTracked, boolean expiryTracked,
                           IssueClassification classification, Integer defaultReturnDays, UUID ingredientId,
                           String ingredientName, String ingredientUnit, BigDecimal ingredientFactor, boolean active,
                           BigDecimal available, BigDecimal quarantine, BigDecimal onLoan, BigDecimal value,
                           StockStatus stockStatus, int storesHolding, long version, Instant updatedAt) {}

    public record ItemDetail(ItemView item, List<BalanceView> balances) {}

    /** A slim item for pickers: what a requisition needs, without values or other stores' stock. */
    public record ItemOption(UUID id, String sku, String name, String categoryName, String unitCode, boolean decimalUnit,
                             IssueClassification classification, Integer defaultReturnDays, BigDecimal available) {}

    /** {@code value} here is the available stock only. */
    public record BalanceView(UUID storeId, String storeName, UUID branchId, String branchName, UUID itemId, String sku,
                              String itemName, UUID categoryId, String categoryName, String unitCode,
                              IssueClassification classification, BigDecimal available, BigDecimal quarantine,
                              BigDecimal onLoan, BigDecimal unitCost, BigDecimal value, BigDecimal reorderLevel,
                              StockStatus status, Instant updatedAt) {}

    public record MovementView(UUID id, Instant createdAt, UUID storeId, String storeName, UUID branchId, String branchName,
                               UUID itemId, String sku, String itemName, String unitCode, MovementType type,
                               StockState state, BigDecimal quantity, BigDecimal unitCost, BigDecimal previousBalance,
                               BigDecimal resultingBalance, String referenceType, UUID referenceId, String referenceNo,
                               UUID departmentId, String departmentName, String reason, UUID actorId, String actorName) {}
}
