package com.restaurantmanager.core.kitchen;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The kitchen boundary: chefs run the kitchen, cashiers keep the till, and administrators can grant kitchen work. */
class KitchenAccessIntegrationTest extends BaseIntegrationTest {
    private UserEntity admin;
    private UserEntity manager;
    private UserEntity cashier;
    private UserEntity chef;
    private MenuItemEntity jollof;
    private UUID ingredientId;
    private UUID branchId;

    @org.springframework.beans.factory.annotation.Autowired
    private com.restaurantmanager.core.branch.BranchRepository branchRepository;

    @BeforeEach
    void setUp() throws Exception {
        admin = createUser("Admin", "+233271000001", null, "secret123", Role.ADMIN);
        manager = createUser("Manager", "+233271000002", null, "secret123", Role.MANAGER);
        cashier = createUser("Cashier", "+233271000003", null, "secret123", Role.CASHIER);
        com.restaurantmanager.core.branch.BranchEntity branch = new com.restaurantmanager.core.branch.BranchEntity();
        branch.setCode("KIT-" + UUID.randomUUID().toString().substring(0, 6));
        branch.setName("Kitchen branch");
        branch.setActive(true);
        branchId = branchRepository.save(branch).getId();
        chef = createUser("Chef", "+233271000004", null, "secret123", Role.CHEF);
        chef.setBranch(branch);
        chef = userRepository.save(chef);
        CategoryEntity category = new CategoryEntity();
        category.setName("Kitchen " + UUID.randomUUID());
        category.setDisplayOrder(1);
        category.setActive(true);
        category = categoryRepository.save(category);
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(category);
        item.setName("Jollof");
        item.setPrice(new BigDecimal("80.00"));
        item.setAvailable(true);
        item.setActive(true);
        jollof = menuItemRepository.save(item);
        JsonNode ingredient = json(send(post("/inventory/ingredients"), admin,
                "{\"name\":\"Rice\",\"unit\":\"g\",\"lowStockThreshold\":100,\"costPerUnit\":0.01}").andExpect(status().isCreated()));
        ingredientId = UUID.fromString(ingredient.get("id").asText());
    }

    @Test
    void chef_runsTheKitchen_butNothingElse() throws Exception {
        JsonNode access = json(mockMvc.perform(get("/kitchen/me/access").header("Authorization", bearer(chef))).andExpect(status().isOk()));
        assertThat(access.get("permissions")).hasSize(5);

        UUID orderId = paidPickupOrder();
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(chef))).andExpect(status().isOk())
                .andExpect(jsonPath("$.columns.CONFIRMED[?(@.orderId == '%s')]".formatted(orderId)).exists());
        setStatus(orderId, "PREPARING", chef).andExpect(status().isOk());
        setStatus(orderId, "READY", chef).andExpect(status().isOk());
        // handing the order over is the front of house's job
        setStatus(orderId, "COMPLETED", chef).andExpect(status().isForbidden());

        mockMvc.perform(get("/inventory/ingredients").header("Authorization", bearer(chef))).andExpect(status().isOk());
        send(post("/inventory/ingredients/" + ingredientId + "/restock"), chef, "{\"quantity\":500,\"supplier\":\"Rice Mills\",\"branchId\":\"" + branchId + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.stockQuantity").value(500));
        JsonNode receipts = json(mockMvc.perform(get("/inventory/receipts").header("Authorization", bearer(chef))).andExpect(status().isOk()));
        assertThat(receipts.get(0).get("ingredientName").asText()).isEqualTo("Rice");
        assertThat(receipts.get(0).at("/movement/reason").asText()).isEqualTo("RESTOCK");

        // no till, no admin, no HR, no store management
        mockMvc.perform(post("/orders").header("Authorization", bearer(chef)).contentType(MediaType.APPLICATION_JSON)
                .content(pickupBody())).andExpect(status().isForbidden());
        mockMvc.perform(get("/users").header("Authorization", bearer(chef))).andExpect(status().isForbidden());
        mockMvc.perform(get("/hr/employees").header("Authorization", bearer(chef))).andExpect(status().isForbidden());
        mockMvc.perform(get("/store/items").header("Authorization", bearer(chef))).andExpect(status().isForbidden());
        mockMvc.perform(get("/settings/payments").header("Authorization", bearer(chef))).andExpect(status().isForbidden());

        assertThat(auditLogRepository.findByAction(AuditAction.KITCHEN_ORDER_UPDATED))
                .anyMatch(a -> orderId.equals(a.getEntityId()) && a.getMetadata().contains("READY"));
        assertThat(auditLogRepository.findByAction(AuditAction.KITCHEN_STOCK_RECEIVED))
                .anyMatch(a -> ingredientId.equals(a.getEntityId()));
    }

    @Test
    void cashier_keepsTheTill_butCannotWorkTheKitchen() throws Exception {
        JsonNode access = json(mockMvc.perform(get("/kitchen/me/access").header("Authorization", bearer(cashier))).andExpect(status().isOk()));
        assertThat(access.get("permissions")).isEmpty();

        UUID orderId = paidPickupOrder(); // the cashier still takes and charges orders
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(cashier))).andExpect(status().isForbidden());
        setStatus(orderId, "PREPARING", cashier).andExpect(status().isForbidden());
        String itemId = json(mockMvc.perform(get("/orders/" + orderId).header("Authorization", bearer(cashier)))
                .andExpect(status().isOk())).at("/items/0/id").asText();
        send(patch("/orders/" + orderId + "/items/" + itemId + "/ready"), cashier, "{\"ready\":true}").andExpect(status().isForbidden());
        mockMvc.perform(get("/inventory/ingredients").header("Authorization", bearer(cashier))).andExpect(status().isForbidden());
        mockMvc.perform(get("/inventory/receipts").header("Authorization", bearer(cashier))).andExpect(status().isForbidden());
        send(post("/inventory/ingredients/" + ingredientId + "/restock"), cashier, "{\"quantity\":5}").andExpect(status().isForbidden());

        // front-of-house steps are unchanged: the kitchen marks it ready, the cashier hands it over
        setStatus(orderId, "PREPARING", chef).andExpect(status().isOk());
        setStatus(orderId, "READY", chef).andExpect(status().isOk());
        String code = orderRepository.findById(orderId).orElseThrow().getPickupCode();
        send(patch("/orders/" + orderId + "/status"), cashier, "{\"status\":\"COMPLETED\",\"pickupCode\":\"" + code + "\"}")
                .andExpect(status().isOk());
    }

    @Test
    void admin_canGrantKitchenWork_toOneCashier_andEveryChangeIsAudited() throws Exception {
        String grant = "{\"permissions\":[\"kitchen.orders.view\",\"kitchen.orders.update\"]}";
        send(put("/kitchen/access/grants/" + cashier.getId()), manager, grant).andExpect(status().isForbidden());
        send(put("/kitchen/access/grants/" + chef.getId()), admin, grant).andExpect(status().isBadRequest());
        send(put("/kitchen/access/grants/" + cashier.getId()), admin, "{\"permissions\":[\"kitchen.everything\"]}").andExpect(status().isBadRequest());
        send(put("/kitchen/access/grants/" + cashier.getId()), admin, grant).andExpect(status().isOk())
                .andExpect(jsonPath("$.grantedPermissions.length()").value(2));

        UUID orderId = paidPickupOrder();
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(cashier))).andExpect(status().isOk());
        setStatus(orderId, "PREPARING", cashier).andExpect(status().isOk());
        // only what was granted: no kitchen stock
        mockMvc.perform(get("/inventory/ingredients").header("Authorization", bearer(cashier))).andExpect(status().isForbidden());

        assertThat(auditLogRepository.findByAction(AuditAction.KITCHEN_PERMISSIONS_CHANGED))
                .anyMatch(a -> cashier.getId().equals(a.getEntityId()) && a.getMetadata().contains("kitchen.orders.update"));

        // taking it away takes effect at once
        send(put("/kitchen/access/grants/" + cashier.getId()), admin, "{\"permissions\":[]}").andExpect(status().isOk());
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(cashier))).andExpect(status().isForbidden());
    }

    @Test
    void customers_andOtherStaff_neverSeeTheKitchen() throws Exception {
        UserEntity customer = createUser("Guest", "+233271000005", null, "secret123", Role.CUSTOMER);
        UserEntity hr = createUser("HR", "+233271000006", null, "secret123", Role.HR);
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(customer))).andExpect(status().isForbidden());
        mockMvc.perform(get("/kds/board").header("Authorization", bearer(hr))).andExpect(status().isForbidden());
        mockMvc.perform(get("/inventory/ingredients").header("Authorization", bearer(hr))).andExpect(status().isForbidden());
        mockMvc.perform(get("/kds/board")).andExpect(status().isUnauthorized());
    }

    private UUID paidPickupOrder() throws Exception {
        JsonNode order = json(mockMvc.perform(post("/orders").header("Authorization", bearer(cashier))
                .contentType(MediaType.APPLICATION_JSON).content(pickupBody())).andExpect(status().isCreated()));
        UUID id = UUID.fromString(order.get("id").asText());
        send(post("/payments/initiate"), cashier,
                "{\"orderId\":\"%s\",\"method\":\"CASH\",\"idempotencyKey\":\"pay-%s\"}".formatted(id, id)).andExpect(status().isCreated());
        return id;
    }

    private String pickupBody() {
        return "{\"type\":\"PICKUP\",\"items\":[{\"menuItemId\":\"%s\",\"quantity\":1}]}".formatted(jollof.getId());
    }

    private ResultActions setStatus(UUID orderId, String next, UserEntity by) throws Exception {
        return send(patch("/orders/" + orderId + "/status"), by, "{\"status\":\"" + next + "\"}");
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, UserEntity by, String body)
            throws Exception {
        return mockMvc.perform(request.header("Authorization", bearer(by)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String bearer(UserEntity user) {
        return "Bearer " + accessToken(user);
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
