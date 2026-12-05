package com.restaurantmanager.core.store.catalog;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.inventory.IngredientRepository;
import com.restaurantmanager.core.store.common.Quantities;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.common.Texts;
import com.restaurantmanager.core.store.ledger.StoreMovementRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Units, categories and inventory items, including each item's unit conversions. */
@Service
public class CatalogService {
    private final StoreUnitRepository unitRepository;
    private final StoreCategoryRepository categoryRepository;
    private final StoreItemRepository itemRepository;
    private final StoreItemUnitRepository itemUnitRepository;
    private final StoreMovementRepository movementRepository;
    private final IngredientRepository ingredientRepository;
    private final StoreAuditService audit;

    public CatalogService(StoreUnitRepository unitRepository, StoreCategoryRepository categoryRepository,
                          StoreItemRepository itemRepository, StoreItemUnitRepository itemUnitRepository,
                          StoreMovementRepository movementRepository, IngredientRepository ingredientRepository,
                          StoreAuditService audit) {
        this.unitRepository = unitRepository;
        this.categoryRepository = categoryRepository;
        this.itemRepository = itemRepository;
        this.itemUnitRepository = itemUnitRepository;
        this.movementRepository = movementRepository;
        this.ingredientRepository = ingredientRepository;
        this.audit = audit;
    }

    // ------------------------------------------------------------ units

    @Transactional(readOnly = true)
    public List<UnitView> units() {
        return unitRepository.findAllByOrderByNameAsc().stream().map(UnitView::from).toList();
    }

    @Transactional
    public UnitView saveUnit(UUID id, UnitRequest request, UUID actorId) {
        StoreUnitEntity unit = id == null ? new StoreUnitEntity()
                : unitRepository.findById(id).orElseThrow(() -> new ApiException(404, "Unit not found"));
        String code = request.code().trim().toUpperCase();
        boolean taken = id == null ? unitRepository.existsByCodeIgnoreCase(code) : unitRepository.existsByCodeIgnoreCaseAndIdNot(code, id);
        if (taken) {
            throw new ApiException(409, "A unit with code " + code + " already exists");
        }
        if (id != null && unit.isAllowsDecimal() && !request.allowsDecimal()) {
            throw new ApiException(400, "A unit already counted in fractions cannot be switched to whole numbers");
        }
        unit.setCode(code);
        unit.setName(request.name().trim());
        unit.setAllowsDecimal(request.allowsDecimal());
        if (request.active() != null) {
            unit.setActive(request.active());
        }
        StoreUnitEntity saved = unitRepository.save(unit);
        audit.log(actorId, AuditAction.STORE_CONFIG_CHANGED, "StoreUnit", saved.getId(), Map.of("code", code, "change", id == null ? "created" : "updated"));
        return UnitView.from(saved);
    }

    // ------------------------------------------------------------ categories

    @Transactional(readOnly = true)
    public List<CategoryView> categories() {
        List<StoreCategoryEntity> all = categoryRepository.findAllByOrderByNameAsc();
        Map<UUID, String> names = new HashMap<>();
        all.forEach(c -> names.put(c.getId(), c.getName()));
        return all.stream().map(c -> CategoryView.from(c, names.get(c.getParentId()))).toList();
    }

    @Transactional
    public CategoryView saveCategory(UUID id, CategoryRequest request, UUID actorId) {
        StoreCategoryEntity category = id == null ? new StoreCategoryEntity()
                : categoryRepository.findById(id).orElseThrow(() -> new ApiException(404, "Category not found"));
        String code = request.code().trim().toUpperCase();
        boolean taken = id == null ? categoryRepository.existsByCodeIgnoreCase(code) : categoryRepository.existsByCodeIgnoreCaseAndIdNot(code, id);
        if (taken) {
            throw new ApiException(409, "A category with code " + code + " already exists");
        }
        StoreCategoryEntity parent = null;
        if (request.parentId() != null) {
            parent = categoryRepository.findById(request.parentId()).orElseThrow(() -> new ApiException(404, "Parent category not found"));
            if (parent.getId().equals(id)) {
                throw new ApiException(400, "A category cannot be its own parent");
            }
            if (parent.getParentId() != null) {
                throw new ApiException(400, "Subcategories go one level deep: choose a top-level category as the parent");
            }
            if (id != null && categoryRepository.existsByParentId(id)) {
                throw new ApiException(400, "This category has subcategories, so it cannot become a subcategory itself");
            }
        }
        category.setCode(code);
        category.setName(request.name().trim());
        category.setParentId(parent == null ? null : parent.getId());
        category.setDescription(Texts.trimToNull(request.description()));
        if (request.active() != null) {
            category.setActive(request.active());
        }
        StoreCategoryEntity saved = categoryRepository.save(category);
        audit.log(actorId, AuditAction.STORE_CONFIG_CHANGED, "StoreCategory", saved.getId(), Map.of("code", code, "change", id == null ? "created" : "updated"));
        return CategoryView.from(saved, parent == null ? null : parent.getName());
    }

    // ------------------------------------------------------------ items

    @Transactional(readOnly = true)
    public StoreItemEntity item(UUID id) {
        return itemRepository.findById(id).orElseThrow(() -> new ApiException(404, "Item not found"));
    }

    @Transactional(readOnly = true)
    public List<StoreItemUnitEntity> unitsOf(UUID itemId) {
        return itemUnitRepository.findByItemId(itemId);
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<StoreItemUnitEntity>> unitsOf(Set<UUID> itemIds) {
        Map<UUID, List<StoreItemUnitEntity>> byItem = new HashMap<>();
        if (itemIds.isEmpty()) return byItem;
        for (StoreItemUnitEntity u : itemUnitRepository.findByItemIdIn(itemIds)) {
            byItem.computeIfAbsent(u.getItemId(), k -> new ArrayList<>()).add(u);
        }
        return byItem;
    }

    /**
     * Converts a quantity counted in {@code unitId} (null = the base unit) into the item's base unit, e.g. 5 cartons of
     * 24 bottles into 120 bottles. The result must be a valid base quantity (whole for countable base units).
     */
    @Transactional(readOnly = true)
    public BigDecimal toBase(StoreItemEntity item, UUID unitId, BigDecimal quantity, String label) {
        if (unitId == null || unitId.equals(item.getBaseUnit().getId())) {
            return Quantities.nonZero(quantity, item.getBaseUnit(), label);
        }
        StoreItemUnitEntity conversion = itemUnitRepository.findByItemId(item.getId()).stream()
                .filter(u -> u.getUnit().getId().equals(unitId))
                .findFirst()
                .orElseThrow(() -> new ApiException(400, "That unit is not set up for " + item.getName()));
        Quantities.nonZero(quantity, conversion.getUnit(), label);
        BigDecimal base = quantity.multiply(conversion.getFactor());
        return Quantities.nonZero(base.stripTrailingZeros(), item.getBaseUnit(), label + " in " + item.getBaseUnit().getName().toLowerCase() + "s");
    }

    @Transactional
    public StoreItemEntity saveItem(UUID id, ItemRequest request, UUID actorId) {
        StoreItemEntity item = id == null ? new StoreItemEntity()
                : itemRepository.findById(id).orElseThrow(() -> new ApiException(404, "Item not found"));
        if (id != null && request.version() != null && request.version() != item.getVersion()) {
            throw new ApiException(409, "Someone else changed this item. Reload it and try again");
        }
        String sku = request.sku().trim().toUpperCase();
        if (id == null ? itemRepository.existsBySkuIgnoreCase(sku) : itemRepository.existsBySkuIgnoreCaseAndIdNot(sku, id)) {
            throw new ApiException(409, "Another item already uses SKU " + sku);
        }
        String barcode = Texts.trimToNull(request.barcode());
        if (barcode != null && (id == null ? itemRepository.existsByBarcode(barcode) : itemRepository.existsByBarcodeAndIdNot(barcode, id))) {
            throw new ApiException(409, "Another item already uses barcode " + barcode);
        }
        StoreCategoryEntity category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new ApiException(404, "Category not found"));
        if (category.getParentId() != null) {
            throw new ApiException(400, "Choose a top-level category; put the subcategory in its own field");
        }
        StoreCategoryEntity subcategory = null;
        if (request.subcategoryId() != null) {
            subcategory = categoryRepository.findById(request.subcategoryId()).orElseThrow(() -> new ApiException(404, "Subcategory not found"));
            if (!category.getId().equals(subcategory.getParentId())) {
                throw new ApiException(400, subcategory.getName() + " is not a subcategory of " + category.getName());
            }
        }
        StoreUnitEntity baseUnit = unitRepository.findById(request.baseUnitId()).orElseThrow(() -> new ApiException(404, "Unit not found"));
        boolean hasHistory = id != null && movementRepository.existsByItemId(id);
        if (id != null && hasHistory && !item.getBaseUnit().getId().equals(baseUnit.getId())) {
            throw new ApiException(400, "Stock has already moved in " + item.getBaseUnit().getName().toLowerCase()
                    + "s, so the base unit cannot change. Create a new item instead");
        }

        // conversions: one per unit, never the base unit, factor > 0
        Map<UUID, BigDecimal> conversions = new LinkedHashMap<>();
        for (UnitConversionRequest c : request.units() == null ? List.<UnitConversionRequest>of() : request.units()) {
            if (c.unitId().equals(baseUnit.getId())) {
                throw new ApiException(400, "The base unit needs no conversion");
            }
            if (c.factor() == null || c.factor().signum() <= 0) {
                throw new ApiException(400, "Each conversion needs a factor greater than zero");
            }
            if (c.factor().stripTrailingZeros().scale() > 4) {
                throw new ApiException(400, "Conversion factors can have at most 4 decimal places");
            }
            if (conversions.put(c.unitId(), c.factor()) != null) {
                throw new ApiException(400, "Each unit may appear once in the conversions");
            }
        }
        Map<UUID, StoreUnitEntity> units = new HashMap<>();
        unitRepository.findAllById(conversions.keySet()).forEach(u -> units.put(u.getId(), u));
        if (units.size() != conversions.size()) {
            throw new ApiException(404, "Unit not found");
        }
        for (Map.Entry<UUID, BigDecimal> c : conversions.entrySet()) {
            if (!baseUnit.isAllowsDecimal() && c.getValue().stripTrailingZeros().scale() > 0) {
                throw new ApiException(400, "1 " + units.get(c.getKey()).getName().toLowerCase() + " must be a whole number of "
                        + baseUnit.getName().toLowerCase() + "s");
            }
        }
        StoreUnitEntity purchaseUnit = null;
        if (request.purchaseUnitId() != null && !request.purchaseUnitId().equals(baseUnit.getId())) {
            purchaseUnit = units.get(request.purchaseUnitId());
            if (purchaseUnit == null) {
                throw new ApiException(400, "Add a conversion for the purchase unit (how many base units it holds)");
            }
        }
        if (request.maxLevel() != null && request.minLevel() != null && request.maxLevel().compareTo(request.minLevel()) < 0) {
            throw new ApiException(400, "Maximum stock level cannot be below the minimum");
        }
        BigDecimal ingredientFactor = BigDecimal.ONE;
        if (request.ingredientId() != null) {
            if (!ingredientRepository.existsById(request.ingredientId())) {
                throw new ApiException(404, "Ingredient not found");
            }
            if (request.classification() == IssueClassification.RETURNABLE) {
                throw new ApiException(400, "Only consumable (non-returnable) items can supply a kitchen ingredient");
            }
            var other = itemRepository.findByIngredientId(request.ingredientId());
            if (other.isPresent() && (id == null || !other.get().getId().equals(id))) {
                throw new ApiException(409, "That ingredient is already supplied by " + other.get().getSku() + " " + other.get().getName());
            }
            if (request.ingredientFactor() != null) {
                if (request.ingredientFactor().signum() <= 0) {
                    throw new ApiException(400, "Ingredient units per item unit must be greater than zero");
                }
                ingredientFactor = request.ingredientFactor().setScale(6, RoundingMode.HALF_UP);
            }
        }

        IssueClassification before = id == null ? null : item.getClassification();
        item.setSku(sku);
        item.setBarcode(barcode);
        item.setName(request.name().trim());
        item.setDescription(Texts.trimToNull(request.description()));
        item.setCategory(category);
        item.setSubcategory(subcategory);
        item.setBaseUnit(baseUnit);
        item.setPurchaseUnit(purchaseUnit);
        item.setCostPrice(request.costPrice() == null ? null : request.costPrice().setScale(4, RoundingMode.HALF_UP));
        item.setMinLevel(Quantities.nonNegative(Quantities.zeroIfNull(request.minLevel()), baseUnit, "Minimum level"));
        item.setMaxLevel(request.maxLevel() == null ? null : Quantities.nonNegative(request.maxLevel(), baseUnit, "Maximum level"));
        item.setReorderLevel(Quantities.nonNegative(Quantities.zeroIfNull(request.reorderLevel()), baseUnit, "Reorder level"));
        item.setPreferredSupplier(Texts.trimToNull(request.preferredSupplier()));
        item.setStorageLocation(Texts.trimToNull(request.storageLocation()));
        item.setBatchTracked(Boolean.TRUE.equals(request.batchTracked()));
        item.setExpiryTracked(Boolean.TRUE.equals(request.expiryTracked()));
        item.setClassification(request.classification());
        item.setDefaultReturnDays(request.classification() == IssueClassification.RETURNABLE ? request.defaultReturnDays() : null);
        item.setIngredientId(request.ingredientId());
        item.setIngredientFactor(ingredientFactor);
        if (request.active() != null) {
            item.setActive(request.active());
        }
        StoreItemEntity saved = itemRepository.saveAndFlush(item);

        // replace conversions
        List<StoreItemUnitEntity> existing = itemUnitRepository.findByItemId(saved.getId());
        Set<UUID> keep = new HashSet<>();
        for (StoreItemUnitEntity row : existing) {
            BigDecimal factor = conversions.get(row.getUnit().getId());
            if (factor == null) {
                itemUnitRepository.delete(row);
            } else {
                keep.add(row.getUnit().getId());
                if (factor.compareTo(row.getFactor()) != 0) {
                    if (hasHistory) {
                        throw new ApiException(400, "Stock has moved for this item, so 1 " + row.getUnit().getName().toLowerCase()
                                + " must stay " + Quantities.plain(row.getFactor()) + " " + baseUnit.getName().toLowerCase() + "s");
                    }
                    row.setFactor(factor);
                    itemUnitRepository.save(row);
                }
            }
        }
        for (Map.Entry<UUID, BigDecimal> c : conversions.entrySet()) {
            if (keep.contains(c.getKey())) continue;
            StoreItemUnitEntity row = new StoreItemUnitEntity();
            row.setItemId(saved.getId());
            row.setUnit(units.get(c.getKey()));
            row.setFactor(c.getValue());
            itemUnitRepository.save(row);
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sku", sku);
        meta.put("change", id == null ? "created" : "updated");
        meta.put("classification", request.classification().name());
        audit.log(actorId, AuditAction.STORE_ITEM_CHANGED, "StoreItem", saved.getId(), meta);
        if (before != null && before != request.classification()) {
            audit.log(actorId, AuditAction.STORE_CLASSIFICATION_OVERRIDDEN, "StoreItem", saved.getId(),
                    Map.of("scope", "item default", "from", before.name(), "to", request.classification().name()));
        }
        return saved;
    }

    // ------------------------------------------------------------ DTOs

    public record UnitRequest(@NotBlank @Size(max = 12) String code, @NotBlank @Size(max = 60) String name,
                              boolean allowsDecimal, Boolean active) {}

    public record UnitView(UUID id, String code, String name, boolean allowsDecimal, boolean active) {
        public static UnitView from(StoreUnitEntity e) {
            return e == null ? null : new UnitView(e.getId(), e.getCode(), e.getName(), e.isAllowsDecimal(), e.isActive());
        }
    }

    public record CategoryRequest(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 80) String name,
                                  UUID parentId, @Size(max = 500) String description, Boolean active) {}

    public record CategoryView(UUID id, String code, String name, UUID parentId, String parentName, String description, boolean active) {
        static CategoryView from(StoreCategoryEntity e, String parentName) {
            return new CategoryView(e.getId(), e.getCode(), e.getName(), e.getParentId(), parentName, e.getDescription(), e.isActive());
        }
    }

    public record UnitConversionRequest(@NotNull UUID unitId, @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal factor) {}

    public record ItemRequest(@NotBlank @Size(max = 40) String sku,
                              @Size(max = 64) String barcode,
                              @NotBlank @Size(max = 160) String name,
                              @Size(max = 1000) String description,
                              @NotNull UUID categoryId,
                              UUID subcategoryId,
                              @NotNull UUID baseUnitId,
                              UUID purchaseUnitId,
                              List<@Valid UnitConversionRequest> units,
                              @DecimalMin("0") BigDecimal costPrice,
                              @DecimalMin("0") BigDecimal minLevel,
                              @DecimalMin("0") BigDecimal maxLevel,
                              @DecimalMin("0") BigDecimal reorderLevel,
                              @Size(max = 160) String preferredSupplier,
                              @Size(max = 160) String storageLocation,
                              Boolean batchTracked,
                              Boolean expiryTracked,
                              @NotNull IssueClassification classification,
                              @Min(0) @Max(365) Integer defaultReturnDays,
                              UUID ingredientId,
                              @DecimalMin(value = "0", inclusive = false) BigDecimal ingredientFactor,
                              Boolean active,
                              Long version) {}

    public record ConversionView(UUID unitId, String code, String name, BigDecimal factor) {
        public static ConversionView from(StoreItemUnitEntity e) {
            return new ConversionView(e.getUnit().getId(), e.getUnit().getCode(), e.getUnit().getName(), e.getFactor());
        }
    }

    static boolean same(UUID a, UUID b) {
        return Objects.equals(a, b);
    }
}
