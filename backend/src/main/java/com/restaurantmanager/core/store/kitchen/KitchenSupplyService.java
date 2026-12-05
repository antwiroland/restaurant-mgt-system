package com.restaurantmanager.core.store.kitchen;

import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.inventory.InventoryService;
import com.restaurantmanager.core.inventory.InventoryService.SupplyLine;
import com.restaurantmanager.core.store.catalog.IssueClassification;
import com.restaurantmanager.core.store.catalog.StoreItemEntity;
import com.restaurantmanager.core.store.catalog.StoreItemRepository;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.waybill.WaybillEntity;
import com.restaurantmanager.core.store.waybill.WaybillItemEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Joins the store to kitchen stock. When the recipient signs a waybill, every non-returnable line whose store item is
 * linked to a kitchen ingredient is added to that ingredient's stock at the store's branch (FROM_STORE), converted to
 * ingredient units and at the store's cost. Signing happens once and a signed waybill cannot be reversed, so each
 * waybill supplies the kitchen exactly once.
 */
@Service
public class KitchenSupplyService {
    private final InventoryService inventory;
    private final StoreItemRepository itemRepository;
    private final StoreAuditService audit;

    public KitchenSupplyService(InventoryService inventory, StoreItemRepository itemRepository, StoreAuditService audit) {
        this.inventory = inventory;
        this.itemRepository = itemRepository;
        this.audit = audit;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<SupplyLine> supplyFromWaybill(WaybillEntity waybill, StoreEntity store, UUID actorId) {
        Map<UUID, StoreItemEntity> items = itemRepository.findAllById(waybill.getItems().stream().map(WaybillItemEntity::getItemId).toList())
                .stream().collect(Collectors.toMap(StoreItemEntity::getId, Function.identity()));
        List<SupplyLine> supplied = new ArrayList<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (WaybillItemEntity line : waybill.getItems()) {
            StoreItemEntity item = items.get(line.getItemId());
            if (item == null || item.getIngredientId() == null || line.getClassification() != IssueClassification.NON_RETURNABLE) {
                continue;
            }
            BigDecimal factor = item.getIngredientFactor() == null ? BigDecimal.ONE : item.getIngredientFactor();
            BigDecimal quantity = line.getQtyIssued().multiply(factor).setScale(3, RoundingMode.HALF_UP);
            if (quantity.signum() <= 0) {
                continue;
            }
            BigDecimal unitCost = line.getUnitCost() == null ? null : line.getUnitCost().divide(factor, 4, RoundingMode.HALF_UP);
            var movement = inventory.receiveFromStore(item.getIngredientId(), store.getBranchId(), quantity, unitCost,
                    waybill.getWaybillNo(), "From " + store.getName() + " on waybill " + waybill.getWaybillNo(), actorId);
            supplied.add(new SupplyLine(item.getIngredientId(), null, null, movement.changeQuantity(), movement.unitCost(),
                    store.getBranchId()));
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("sku", item.getSku());
            entry.put("ingredientId", item.getIngredientId());
            entry.put("quantity", quantity);
            lines.add(entry);
        }
        if (!lines.isEmpty()) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("waybill", waybill.getWaybillNo());
            meta.put("store", store.getName());
            meta.put("lines", lines);
            audit.log(actorId, AuditAction.STORE_KITCHEN_SUPPLIED, "StoreWaybill", waybill.getId(), meta);
        }
        return supplied;
    }

    /** What a waybill added to kitchen stock, for showing on the waybill. */
    @Transactional(readOnly = true)
    public List<SupplyLine> suppliedBy(WaybillEntity waybill) {
        return inventory.suppliesFor(waybill.getWaybillNo());
    }
}
