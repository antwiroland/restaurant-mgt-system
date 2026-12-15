package com.restaurantmanager.core.order;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.OverrideActionType;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.promotion.DiscountType;
import com.restaurantmanager.core.promotion.PromoCodeEntity;
import com.restaurantmanager.core.promotion.PromoRedemptionEntity;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 7: editing the items of a placed order. */
class OrderEditIntegrationTest extends BaseIntegrationTest {
    private UserEntity cashier;
    private UserEntity manager;
    private MenuItemEntity jollof;
    private MenuItemEntity kelewele;
    private MenuItemEntity juice;

    @BeforeEach
    void setUp() {
        cashier = createUser("Till", "+233240000701", "till@x.com", "secret123", Role.CASHIER);
        manager = createUser("Boss", "+233240000702", "boss@x.com", "secret123", Role.MANAGER);
        jollof = menuItem("Jollof", "20.00");
        kelewele = menuItem("Kelewele", "10.00");
        juice = menuItem("Juice", "8.00");
    }

    @Test
    void previewChangesNothing_saveRepricesAndRecordsTheChange() throws Exception {
        JsonNode order = createOrder(null, line(jollof, 1), line(kelewele, 2));
        UUID orderId = id(order);
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("40.00");
        String jollofLine = itemId(order, jollof);

        String body = edit(0, "{\"itemId\":\"" + jollofLine + "\",\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":2},"
                + "{\"menuItemId\":\"" + juice.getId() + "\",\"quantity\":1}", null, "Guest changed their mind");

        mockMvc.perform(post("/orders/" + orderId + "/items/preview").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preview").value(true))
                .andExpect(jsonPath("$.totalBefore").value(40.00))
                .andExpect(jsonPath("$.totalAfter").value(48.00))
                .andExpect(jsonPath("$.needsApproval").value(false));
        assertThat(orderItemRepository.findByOrderId(orderId)).hasSize(2);
        assertThat(orderRepository.findById(orderId).orElseThrow().getEditVersion()).isZero();

        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.total").value(48.00))
                .andExpect(jsonPath("$.order.editVersion").value(1))
                .andExpect(jsonPath("$.order.items.length()").value(2))
                .andExpect(jsonPath("$.balanceDue").value(48.00));

        // The same edit again is out of date.
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/orders/" + orderId + "/modifications").header("Authorization", bearer(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].editVersion").value(1))
                .andExpect(jsonPath("$[0].reason").value("Guest changed their mind"))
                .andExpect(jsonPath("$[0].totalBefore").value(40.00))
                .andExpect(jsonPath("$[0].totalAfter").value(48.00))
                .andExpect(jsonPath("$[0].before.items.length()").value(2))
                .andExpect(jsonPath("$[0].after.items[1].name").value("Juice"))
                .andExpect(jsonPath("$[0].summary").value("Jollof 1→2 · +1 Juice · removed Kelewele"));

        // The kitchen sees that the order changed, and what (a pickup reaches the kitchen once confirmed).
        OrderEntity confirmed = orderRepository.findById(orderId).orElseThrow();
        confirmed.setStatus(OrderStatus.CONFIRMED);
        orderRepository.save(confirmed);
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(createUser("Chef", "+233270000093", null, "secret123", Role.CHEF))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.columns.CONFIRMED[?(@.orderId == '" + orderId + "')].editVersion").value(1))
                .andExpect(jsonPath("$.columns.CONFIRMED[?(@.orderId == '" + orderId + "')].changeSummary")
                        .value("Jollof 1→2 · +1 Juice · removed Kelewele"));
        assertThat(auditLogRepository.findAll()).anyMatch(log -> log.getAction().name().equals("ORDER_MODIFIED"));
    }

    @Test
    void paidOrderThatNowCostsLess_isRefundedWithManagerApproval() throws Exception {
        JsonNode order = createOrder(null, line(jollof, 1), line(kelewele, 2));
        UUID orderId = id(order);
        payCash(orderId, "40.00");
        String body = edit(0, "{\"itemId\":\"" + itemId(order, jollof) + "\",\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":1}",
                null, "Kelewele not available");

        mockMvc.perform(post("/orders/" + orderId + "/items/preview").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refund").value(20.00))
                .andExpect(jsonPath("$.needsApproval").value(true));

        // A cashier alone cannot take items off a paid, confirmed order.
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        String approval = jwtService.generateOverrideToken(manager.getId(), Role.MANAGER, OverrideActionType.VOID);
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("\"overrideToken\":null", "\"overrideToken\":\"" + approval + "\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAfter").value(20.00))
                .andExpect(jsonPath("$.refund").value(20.00))
                .andExpect(jsonPath("$.paid").value(20.00))
                .andExpect(jsonPath("$.balanceDue").value(0));
        assertThat(paymentRefundRepository.findAll()).singleElement()
                .satisfies(r -> assertThat(r.getAmount()).isEqualByComparingTo("20.00"));
    }

    @Test
    void paidOrderThatNowCostsMore_owesTheDifference() throws Exception {
        JsonNode order = createOrder(null, line(jollof, 1));
        UUID orderId = id(order);
        payCash(orderId, "20.00");
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(edit(0, "{\"itemId\":\"" + itemId(order, jollof) + "\",\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":1},"
                                + "{\"menuItemId\":\"" + juice.getId() + "\",\"quantity\":1}", null, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paid").value(20.00))
                .andExpect(jsonPath("$.balanceDue").value(8.00))
                .andExpect(jsonPath("$.refund").value(0));
    }

    @Test
    void promoThatNoLongerApplies_mustBeRemovedExplicitly() throws Exception {
        PromoCodeEntity promo = new PromoCodeEntity();
        promo.setCode("BIG5");
        promo.setDiscountType(DiscountType.FLAT);
        promo.setDiscountValue(new BigDecimal("5.00"));
        promo.setMinOrderAmount(new BigDecimal("30.00"));
        promo.setActive(true);
        promo.setCreatedAt(Instant.now());
        promoCodeRepository.save(promo);

        JsonNode order = createOrder("BIG5", line(jollof, 1), line(kelewele, 2));
        UUID orderId = id(order);
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo("35.00");
        String onlyJollof = "{\"itemId\":\"" + itemId(order, jollof) + "\",\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":1}";

        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(edit(0, onlyJollof, null, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("BIG5")));
        // Nothing changed: the code still counts once.
        assertThat(promoCodeRepository.findById(promo.getId()).orElseThrow().getUsageCount()).isEqualTo(1);

        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(edit(0, onlyJollof, null, null).replace("\"removePromo\":false", "\"removePromo\":true")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.promoCode").doesNotExist())
                .andExpect(jsonPath("$.totalAfter").value(20.00));
        assertThat(promoCodeRepository.findById(promo.getId()).orElseThrow().getUsageCount()).isZero();
        assertThat(promoRedemptionRepository.findByOrderId(orderId).orElseThrow().getStatus())
                .isEqualTo(PromoRedemptionEntity.Status.REVERSED);
    }

    @Test
    void closedOrders_andCustomers_cannotEdit() throws Exception {
        JsonNode order = createOrder(null, line(jollof, 1));
        UUID orderId = id(order);
        String body = edit(0, "{\"itemId\":\"" + itemId(order, jollof) + "\",\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":3}", null, null);

        UserEntity customer = createUser("Cust", "+233240000703", "c@x.com", "secret123", Role.CUSTOMER);
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        OrderEntity stored = orderRepository.findById(orderId).orElseThrow();
        stored.setStatus(OrderStatus.COMPLETED);
        orderRepository.save(stored);
        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/orders/" + orderId + "/items").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"items\":[]}"))
                .andExpect(status().isBadRequest());
    }

    // ----------------------------------------------------------------------------------------------- helpers

    private String bearer(UserEntity user) {
        return "Bearer " + accessToken(user);
    }

    private static String line(MenuItemEntity item, int quantity) {
        return "{\"menuItemId\":\"" + item.getId() + "\",\"quantity\":" + quantity + "}";
    }

    private static String edit(int version, String lines, String overrideToken, String reason) {
        return "{\"version\":" + version + ",\"items\":[" + lines + "],\"removePromo\":false,\"overrideToken\":"
                + (overrideToken == null ? "null" : "\"" + overrideToken + "\"") + ",\"reason\":"
                + (reason == null ? "null" : "\"" + reason + "\"") + "}";
    }

    private JsonNode createOrder(String promoCode, String... lines) throws Exception {
        String body = "{\"type\":\"PICKUP\",\"pickupTime\":\"" + Instant.now().plusSeconds(1800) + "\",\"items\":["
                + String.join(",", lines) + "]" + (promoCode == null ? "" : ",\"promoCode\":\"" + promoCode + "\"") + "}";
        return objectMapper.readTree(mockMvc.perform(post("/orders").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private void payCash(UUID orderId, String amount) throws Exception {
        mockMvc.perform(post("/payments/initiate").header("Authorization", bearer(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"method\":\"CASH\",\"amountTendered\":" + amount
                                + ",\"idempotencyKey\":\"cash-" + orderId + "\"}"))
                .andExpect(status().isCreated());
    }

    private static UUID id(JsonNode order) {
        return UUID.fromString(order.get("id").asText());
    }

    private static String itemId(JsonNode order, MenuItemEntity item) {
        for (JsonNode line : order.get("items")) {
            if (line.get("menuItemId").asText().equals(item.getId().toString())) {
                return line.get("id").asText();
            }
        }
        throw new AssertionError("no line for " + item.getName());
    }

    private MenuItemEntity menuItem(String name, String price) {
        CategoryEntity category = new CategoryEntity();
        category.setName("Edit-" + name + "-" + System.nanoTime());
        category.setDisplayOrder(1);
        category.setActive(true);
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(categoryRepository.save(category));
        item.setName(name);
        item.setPrice(new BigDecimal(price));
        item.setAvailable(true);
        item.setActive(true);
        return menuItemRepository.save(item);
    }
}
