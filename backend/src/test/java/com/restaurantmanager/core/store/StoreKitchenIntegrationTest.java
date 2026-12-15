package com.restaurantmanager.core.store;

import com.restaurantmanager.core.user.UserEntity;

import com.restaurantmanager.core.common.Role;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.security.WebSocketTopicAuthorizer;
import com.restaurantmanager.core.store.ledger.StoreBalanceRepository;
import com.restaurantmanager.core.store.ledger.StoreStockAlerts;
import com.restaurantmanager.core.store.ledger.StoreStockAlerts.StoreLowStockAlert;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Goods received notes, the store -> kitchen stock link, and store-room low-stock alerts. */
class StoreKitchenIntegrationTest extends StoreIntegrationTestSupport {
    @Autowired
    private StoreBalanceRepository balanceRepository;

    @SpyBean
    private SimpMessagingTemplate messagingTemplate;

    @Autowired
    private WebSocketTopicAuthorizer topicAuthorizer;

    // ------------------------------------------------------------ goods received notes

    @Test
    void goodsReceivedAddsStockAtWeightedAverageCostOnce() throws Exception {
        UUID oil = item("OIL-1", "NON_RETURNABLE", pcs, 5.0, List.of(Map.of("unitId", ctn, "factor", 12)));
        opening(oil, 10);

        // a storekeeper may not register a new supplier while receiving: an unknown name is refused
        postJson("/store/receipts", receipt("grn-0", "Accra Oils Ltd", oil, ctn, 2, 72.0), keeper).andExpect(status().isForbidden());
        supplier("Accra Oils Ltd");
        Map<String, Object> body = receipt("grn-1", "Accra Oils Ltd", oil, ctn, 2, 72.0);
        JsonNode grn = json(postJson("/store/receipts", body, keeper).andExpect(status().isOk()));
        assertThat(grn.get("number").asText()).startsWith("GRN-");
        assertThat(grn.get("totalValue").decimalValue()).isEqualByComparingTo("144.00");
        assertThat(grn.at("/lines/0/quantityBase").decimalValue()).isEqualByComparingTo("24");
        assertThat(grn.at("/lines/0/unitCostBase").decimalValue()).isEqualByComparingTo("6.0000");

        // 10 pcs at 5.00 and 24 pcs at 6.00 -> 194 / 34 = 5.7059
        JsonNode item = json(getJson("/store/items/" + oil, keeper).andExpect(status().isOk()));
        assertThat(item.at("/item/costPrice").decimalValue()).isEqualByComparingTo("5.7059");
        assertThat(balance(oil).get("available").decimalValue()).isEqualByComparingTo("34");

        // the same request key records the delivery once
        JsonNode again = json(postJson("/store/receipts", body, keeper).andExpect(status().isOk()));
        assertThat(again.get("number").asText()).isEqualTo(grn.get("number").asText());
        assertThat(balance(oil).get("available").decimalValue()).isEqualByComparingTo("34");

        JsonNode moves = json(getJson("/store/movements?type=GOODS_RECEIVED&storeId=" + store, keeper).andExpect(status().isOk()));
        assertThat(moves.get("total").asInt()).isEqualTo(1);
        assertThat(moves.at("/items/0/referenceNo").asText()).isEqualTo(grn.get("number").asText());

        JsonNode list = json(getJson("/store/receipts?q=accra", keeper).andExpect(status().isOk()));
        assertThat(list.get("total").asInt()).isEqualTo(1);
    }

    @Test
    void goodsReceivedNeedsPermissionAndAVisibleStore() throws Exception {
        UUID oil = item("OIL-2", "NON_RETURNABLE", pcs, 5.0);
        // department staff cannot receive deliveries
        postJson("/store/receipts", receipt("grn-x", "Supplier", oil, pcs, 1, 5.0), requester).andExpect(status().isForbidden());
        // a storekeeper of another branch cannot receive into this store
        postJson("/store/receipts", receipt("grn-y", "Supplier", oil, pcs, 1, 5.0), keeperB).andExpect(status().is4xxClientError());
        Map<String, Object> noSupplier = receipt("grn-z", " ", oil, pcs, 1, 5.0);
        postJson("/store/receipts", noSupplier, keeper).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ store -> kitchen

    @Test
    void signedWaybillForLinkedItemFillsKitchenStockAtStoreCost() throws Exception {
        UUID rice = ingredient("Rice", "g");
        UUID riceItem = linkedItem("RICE-1", rice, 1000, "NON_RETURNABLE");
        assertThat(json(getJson("/store/items/" + riceItem, keeper)).at("/item/ingredientName").asText()).isEqualTo("Rice");

        // kitchen restock of a store-supplied ingredient is refused: deliveries go through the store
        Map<String, Object> restock = new LinkedHashMap<>();
        restock.put("quantity", 500);
        restock.put("branchId", branchA.getId());
        postJson("/inventory/ingredients/" + rice + "/restock", restock, admin).andExpect(status().isConflict());

        supplier("Rice Mills");
        postJson("/store/receipts", receipt("grn-r", "Rice Mills", riceItem, kg, 20, 12.0), keeper).andExpect(status().isOk());
        JsonNode req = approve(requisition(riceItem, 3));
        // kitchen supplies are received by kitchen staff: a cashier cannot be named to receive them
        UserEntity till = staff("Tina Till", Role.CASHIER, branchA);
        Map<String, Object> toCashier = new LinkedHashMap<>();
        toCashier.put("requestKey", "rice-to-cashier");
        toCashier.put("recipientUserId", till.getId());
        toCashier.put("lines", List.of(Map.of("lineId", req.get("lines").get(0).get("id").asText(), "quantity", 3)));
        postJson("/store/requisitions/" + req.at("/summary/id").asText() + "/issue", toCashier, keeper)
                .andExpect(status().isForbidden());
        assertThat(kitchenStock(rice)).isEqualByComparingTo("0");

        JsonNode wb = json(issue(req, "rice-issue", keeper, 3).andExpect(status().isOk()));
        String wbId = wb.get("id").asText();

        // nothing reaches the kitchen until the recipient signs
        assertThat(kitchenStock(rice)).isEqualByComparingTo("0");

        JsonNode signed = json(postJson("/store/waybills/" + wbId + "/acknowledge", Map.of("signature", signature()), requester)
                .andExpect(status().isOk()));
        assertThat(signed.at("/kitchenSupplies/0/quantity").decimalValue()).isEqualByComparingTo("3000");
        assertThat(signed.at("/kitchenSupplies/0/ingredientName").asText()).isEqualTo("Rice");

        JsonNode kitchen = kitchenRow(rice);
        assertThat(kitchen.get("stockQuantity").decimalValue()).isEqualByComparingTo("3000");
        // 12.00 per kg -> 0.012 per g becomes the ingredient's cost
        assertThat(kitchen.get("costPerUnit").decimalValue()).isEqualByComparingTo("0.012");
        assertThat(kitchen.at("/suppliedBy/sku").asText()).isEqualTo("RICE-1");

        JsonNode moves = json(getJson("/inventory/ingredients/" + rice + "/movements?branchId=" + branchA.getId(), admin)
                .andExpect(status().isOk()));
        assertThat(moves.get(0).get("reason").asText()).isEqualTo("FROM_STORE");
        assertThat(moves.get(0).get("referenceNo").asText()).isEqualTo(wb.get("number").asText());

        // food cost counts the supply as the kitchen's purchases, at the store's cost
        JsonNode foodCost = json(getJson("/inventory/reports/food-cost?branchId=" + branchA.getId(), admin).andExpect(status().isOk()));
        assertThat(foodCost.get("purchasesCost").decimalValue()).isEqualByComparingTo("36.00");

        // the store still shows its own stock going down, once
        assertThat(balance(riceItem).get("available").decimalValue()).isEqualByComparingTo("17");
    }

    @Test
    void ingredientLinkRules() throws Exception {
        UUID oil = ingredient("Palm oil", "l");
        linkedItem("POIL-1", oil, 1, "NON_RETURNABLE");
        // one store item per ingredient
        postJson("/store/items", linkedItemBody("POIL-2", oil, 1, "NON_RETURNABLE"), admin).andExpect(status().isConflict());
        // returnable equipment is never consumed by recipes
        UUID salt = ingredient("Salt", "g");
        postJson("/store/items", linkedItemBody("SALT-R", salt, 1, "RETURNABLE"), admin).andExpect(status().isBadRequest());
        // an unlinked ingredient is still restocked in the kitchen as before
        Map<String, Object> restock = new LinkedHashMap<>();
        restock.put("quantity", 500);
        restock.put("branchId", branchA.getId());
        postJson("/inventory/ingredients/" + salt + "/restock", restock, admin).andExpect(status().isOk());
    }

    // ------------------------------------------------------------ low-stock alerts

    @Test
    void storeLowStockAlertFiresOnceAndRearmsAfterRestock() throws Exception {
        UUID cups = item("CUP-1", "NON_RETURNABLE", pcs, 2.0); // reorder level 5
        opening(cups, 10);
        clearInvocations(messagingTemplate);

        JsonNode req = approve(requisition(cups, 6));
        issue(req, "cups-1", keeper, 6).andExpect(status().isOk());
        ArgumentCaptor<Object> alert = ArgumentCaptor.forClass(Object.class);
        verify(messagingTemplate, atLeastOnce()).convertAndSend(eq(StoreStockAlerts.TOPIC), alert.capture());
        StoreLowStockAlert sent = (StoreLowStockAlert) alert.getValue();
        assertThat(sent.sku()).isEqualTo("CUP-1");
        assertThat(sent.available()).isEqualByComparingTo("4");
        assertThat(sent.threshold()).isEqualByComparingTo("5");
        assertThat(sent.branchId()).isEqualTo(branchA.getId());
        assertThat(flag(cups)).isTrue();

        // still low: no second alert
        clearInvocations(messagingTemplate);
        JsonNode req2 = approve(requisition(cups, 1));
        issue(req2, "cups-2", keeper, 1).andExpect(status().isOk());
        verify(messagingTemplate, never()).convertAndSend(eq(StoreStockAlerts.TOPIC), any(Object.class));

        // restocked above the level: re-armed
        supplier("Cup Co");
        postJson("/store/receipts", receipt("grn-c", "Cup Co", cups, pcs, 20, 2.0), keeper).andExpect(status().isOk());
        assertThat(flag(cups)).isFalse();
    }

    @Test
    void storeAlertTopicIsForStoreStaffOnly() {
        assertThat(topicAuthorizer.canSubscribe(new UserPrincipal(keeper.getId(), keeper.getRole(), branchA.getId()), StoreStockAlerts.TOPIC)).isTrue();
        assertThat(topicAuthorizer.canSubscribe(new UserPrincipal(manager.getId(), manager.getRole(), branchA.getId()), StoreStockAlerts.TOPIC)).isTrue();
        // department staff can request supplies but do not watch store levels
        assertThat(topicAuthorizer.canSubscribe(new UserPrincipal(requester.getId(), requester.getRole(), branchA.getId()), StoreStockAlerts.TOPIC)).isFalse();
        assertThat(topicAuthorizer.canSubscribe(null, StoreStockAlerts.TOPIC)).isFalse();
    }

    // ------------------------------------------------------------ helpers

    private void supplier(String name) throws Exception {
        postJson("/store/suppliers", Map.of("name", name), manager).andExpect(status().isOk());
    }

    private Map<String, Object> receipt(String key, String supplier, UUID itemId, UUID unitId, double qty, double unitCost) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("itemId", itemId);
        line.put("unitId", unitId);
        line.put("quantity", qty);
        line.put("unitCost", unitCost);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestKey", key);
        body.put("storeId", store);
        body.put("supplier", supplier);
        body.put("supplierReference", "INV-77");
        body.put("lines", List.of(line));
        return body;
    }

    private UUID ingredient(String name, String unit) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("unit", unit);
        body.put("lowStockThreshold", 0);
        body.put("costPerUnit", 0.01);
        return id(postJson("/inventory/ingredients?branchId=" + branchA.getId(), body, admin).andExpect(status().isCreated()));
    }

    private Map<String, Object> linkedItemBody(String sku, UUID ingredientId, double factor, String classification) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sku", sku);
        body.put("name", "Item " + sku);
        body.put("categoryId", category);
        body.put("baseUnitId", kg);
        body.put("units", List.of());
        body.put("costPrice", 12.0);
        body.put("classification", classification);
        if ("RETURNABLE".equals(classification)) body.put("defaultReturnDays", 7);
        body.put("ingredientId", ingredientId);
        body.put("ingredientFactor", factor);
        return body;
    }

    private UUID linkedItem(String sku, UUID ingredientId, double factor, String classification) throws Exception {
        JsonNode node = json(postJson("/store/items", linkedItemBody(sku, ingredientId, factor, classification), admin).andExpect(status().isOk()));
        return UUID.fromString(node.at("/item/id").asText());
    }

    private JsonNode kitchenRow(UUID ingredientId) throws Exception {
        for (JsonNode row : json(getJson("/inventory/ingredients?branchId=" + branchA.getId(), admin).andExpect(status().isOk()))) {
            if (row.get("id").asText().equals(ingredientId.toString())) return row;
        }
        throw new AssertionError("ingredient not listed");
    }

    private BigDecimal kitchenStock(UUID ingredientId) throws Exception {
        return kitchenRow(ingredientId).get("stockQuantity").decimalValue();
    }

    private boolean flag(UUID itemId) {
        return balanceRepository.findByStoreIdAndItemId(store, itemId).orElseThrow().isLowStockAlerted();
    }
}
