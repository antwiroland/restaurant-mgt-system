package com.restaurantmanager.core.promotion;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 4: promo code rules, redemption records and reporting. */
class PromoCodeIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private BranchRepository branchRepository;

    private UserEntity manager;
    private UserEntity customer;
    private UserEntity otherCustomer;
    private MenuItemEntity jollof;
    private MenuItemEntity soda;
    private CategoryEntity drinks;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        manager = createUser("Manager", "+233200000201", "mgr-promo@x.com", "secret123", Role.MANAGER);
        customer = createUser("Ama", "+233240000202", "ama-promo@x.com", "secret123", Role.CUSTOMER);
        otherCustomer = createUser("Kofi", "+233240000203", "kofi-promo@x.com", "secret123", Role.CUSTOMER);
        CategoryEntity mains = category("Mains-" + suffix);
        drinks = category("Drinks-" + suffix);
        jollof = dish(mains, "Jollof", "80.00");
        soda = dish(drinks, "Soda", "10.00");
    }

    @Test
    void managerCreatesACodeWithRules_andBadRulesAreRejected() throws Exception {
        createCode("""
                {"code":"bad%","discountType":"FLAT","discountValue":5,"active":true}""").andExpect(status().isBadRequest());
        createCode("""
                {"code":"TOOMUCH","discountType":"PERCENTAGE","discountValue":120,"active":true}""").andExpect(status().isBadRequest());
        createCode("""
                {"code":"FDITEMS","discountType":"FREE_DELIVERY","menuItemIds":["%s"],"active":true}""".formatted(jollof.getId()))
                .andExpect(status().isBadRequest());
        createCode("""
                {"code":"NOBODY","discountType":"FLAT","discountValue":5,"customerSpecific":true,"customerPhones":["0249999999"],"active":true}""")
                .andExpect(status().isBadRequest());

        createCode("""
                {"code":"welcome10","description":"Welcome","discountType":"PERCENTAGE","discountValue":10,
                 "startsAt":"%s","perCustomerLimit":1,"channels":["WEB","MOBILE"],"active":true}""".formatted(Instant.now().minusSeconds(60)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("WELCOME10"))
                .andExpect(jsonPath("$.perCustomerLimit").value(1))
                .andExpect(jsonPath("$.channels.length()").value(2));

        // Old clients that only send the basics still work.
        createCode("""
                {"code":"BASIC5","discountType":"FLAT","discountValue":5,"minOrderAmount":0,"active":true}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channels.length()").value(0));

        assertThat(auditLogRepository.findAll()).anyMatch(log -> log.getAction() == com.restaurantmanager.core.common.AuditAction.PROMO_CODE_CHANGED);
    }

    @Test
    void perCustomerLimit_isEnforced_andReleasedWhenTheOrderIsCancelled() throws Exception {
        createCode("""
                {"code":"ONCE","discountType":"FLAT","discountValue":5,"perCustomerLimit":1,"active":true}""").andExpect(status().isCreated());

        JsonNode first = json(placePickup(customer, "ONCE", "WEB").andExpect(status().isCreated()));
        assertThat(first.get("promoDiscount").decimalValue()).isEqualByComparingTo("5.00");

        placePickup(customer, "ONCE", "WEB")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You have already used this promo code"));
        // Another customer is unaffected.
        placePickup(otherCustomer, "ONCE", "WEB").andExpect(status().isCreated());

        mockMvc.perform(delete("/orders/" + first.get("id").asText()).header("Authorization", bearer(customer)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isLessThan(300));
        assertThat(promoRedemptionRepository.findByOrderId(UUID.fromString(first.get("id").asText())).orElseThrow().getStatus())
                .isEqualTo(PromoRedemptionEntity.Status.REVERSED);

        placePickup(customer, "ONCE", "WEB").andExpect(status().isCreated());
    }

    @Test
    void concurrentOrdersBySameCustomerRedeemAPerCustomerCodeOnce() throws Exception {
        createCode("""
                {"code":"RACE","discountType":"FLAT","discountValue":5,"perCustomerLimit":1,"active":true}""").andExpect(status().isCreated());
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Callable<Integer> call = () -> placePickup(customer, "RACE", "WEB").andReturn().getResponse().getStatus();
                results.add(pool.submit(call));
            }
            int created = 0;
            for (Future<Integer> result : results) {
                if (result.get() == 201) {
                    created++;
                }
            }
            assertThat(created).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        PromoCodeEntity race = promoCodeRepository.findByCodeIgnoreCase("RACE").orElseThrow();
        assertThat(race.getUsageCount()).isEqualTo(1);
        assertThat(promoRedemptionRepository.countActiveForCustomer(race.getId(), customer.getId(), null)).isEqualTo(1);
    }

    @Test
    void channelRestrictedCodes() throws Exception {
        createCode("""
                {"code":"WEBONLY","discountType":"FLAT","discountValue":5,"channels":["WEB"],"active":true}""").andExpect(status().isCreated());
        placePickup(customer, "WEBONLY", "MOBILE")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This promo code can't be used for app orders"));
        placePickup(customer, "WEBONLY", "WEB").andExpect(status().isCreated());

        // The quote applies the same rule, so the price shown is the price charged.
        mockMvc.perform(post("/orders/quote").header("Authorization", bearer(customer)).header("X-Client-Channel", "MOBILE")
                        .contentType(MediaType.APPLICATION_JSON).content(pickupBody("WEBONLY")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void itemScopedCodeDiscountsOnlyMatchingDishes() throws Exception {
        createCode("""
                {"code":"DRINKS50","discountType":"PERCENTAGE","discountValue":50,"categoryIds":["%s"],"active":true}""".formatted(drinks.getId()))
                .andExpect(status().isCreated());
        // 1 x jollof (80) + 2 x soda (20): 50% of 20.
        JsonNode order = json(placePickup(customer, "DRINKS50", "WEB").andExpect(status().isCreated()));
        assertThat(order.get("promoDiscount").decimalValue()).isEqualByComparingTo("10.00");

        mockMvc.perform(post("/orders").header("Authorization", bearer(customer)).header("X-Client-Channel", "WEB")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"promoCode\":\"DRINKS50\",\"items\":[{\"menuItemId\":\"%s\",\"quantity\":1}]}"
                                .formatted(jollof.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This promo code doesn't apply to any items in your order"));
    }

    @Test
    void freeDeliveryWaivesTheDeliveryFeeAndIsRejectedForPickup() throws Exception {
        BranchEntity branch = new BranchEntity();
        branch.setCode("FD-" + UUID.randomUUID().toString().substring(0, 6));
        branch.setName("Osu");
        branch.setActive(true);
        branch = branchRepository.save(branch);
        String zone = mockMvc.perform(post("/delivery/zones").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Osu\",\"branchId\":\"%s\",\"fee\":12,\"minOrderAmount\":0,\"estimatedMinutes\":30}".formatted(branch.getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String zoneId = objectMapper.readTree(zone).get("id").asText();
        createCode("""
                {"code":"FREEDEL","discountType":"FREE_DELIVERY","active":true}""").andExpect(status().isCreated());

        String body = "{\"type\":\"DELIVERY\",\"deliveryAddress\":\"12 Oxford St\",\"deliveryZoneId\":\"%s\",\"promoCode\":\"FREEDEL\",\"items\":%s}"
                .formatted(zoneId, items());
        JsonNode quote = json(mockMvc.perform(post("/orders/quote").header("Authorization", bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()));
        assertThat(quote.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(quote.get("deliveryFeeWaived").decimalValue()).isEqualByComparingTo("12.00");

        JsonNode order = json(mockMvc.perform(post("/orders").header("Authorization", bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()));
        assertThat(order.get("deliveryFee").decimalValue()).isEqualByComparingTo("0");
        assertThat(order.get("deliveryFeeWaived").decimalValue()).isEqualByComparingTo("12.00");
        assertThat(order.get("promoDiscount").decimalValue()).isEqualByComparingTo("0");
        assertThat(order.get("total").decimalValue()).isEqualByComparingTo(quote.get("total").decimalValue());

        placePickup(customer, "FREEDEL", "WEB")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This promo code is for delivery orders"));
    }

    @Test
    void customerSpecificCodeOnlyWorksForListedCustomers() throws Exception {
        createCode("""
                {"code":"VIPAMA","discountType":"FLAT","discountValue":5,"customerSpecific":true,"customerPhones":["0240000202"],"active":true}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerPhones[0]").value("+233240000202"));
        placePickup(otherCustomer, "VIPAMA", "WEB")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This promo code is not available for your account"));
        placePickup(customer, "VIPAMA", "WEB").andExpect(status().isCreated());

        mockMvc.perform(get("/promotions/codes/validate/vipama").param("subtotal", "50").header("Authorization", bearer(otherCustomer)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/promotions/codes/validate/vipama").param("subtotal", "50").header("Authorization", bearer(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void redemptionsAndReportShowUsesAndDiscountGiven() throws Exception {
        String id = json(createCode("""
                {"code":"REPORT5","discountType":"FLAT","discountValue":5,"active":true}""").andExpect(status().isCreated())).get("id").asText();
        Instant from = Instant.now().minusSeconds(5);
        placePickup(customer, "REPORT5", "WEB").andExpect(status().isCreated());
        JsonNode cancelled = json(placePickup(otherCustomer, "REPORT5", "MOBILE").andExpect(status().isCreated()));
        mockMvc.perform(delete("/orders/" + cancelled.get("id").asText()).header("Authorization", bearer(otherCustomer)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isLessThan(300));

        mockMvc.perform(get("/promotions/codes/" + id + "/redemptions").header("Authorization", bearer(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].customerPhoneMasked").value(org.hamcrest.Matchers.startsWith("••••")));

        mockMvc.perform(get("/promotions/codes/report").header("Authorization", bearer(manager))
                        .param("from", from.toString()).param("to", Instant.now().plusSeconds(5).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUses").value(1))
                .andExpect(jsonPath("$.totalDiscount").value(5.0))
                .andExpect(jsonPath("$.codes[0].code").value("REPORT5"))
                .andExpect(jsonPath("$.codes[0].reversed").value(1));

        mockMvc.perform(get("/promotions/codes").header("Authorization", bearer(manager)))
                .andExpect(jsonPath("$[0].redemptionCount").value(1))
                .andExpect(jsonPath("$[0].discountGiven").value(5.0));

        mockMvc.perform(get("/promotions/codes/report").header("Authorization", bearer(customer))
                        .param("from", from.toString()).param("to", Instant.now().toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    void deactivatingAndEditingAreAudited_andTheClientPricedEndpointIsRetired() throws Exception {
        String id = json(createCode("""
                {"code":"TOGGLE","discountType":"FLAT","discountValue":5,"active":true}""").andExpect(status().isCreated())).get("id").asText();
        mockMvc.perform(patch("/promotions/codes/" + id + "/status").header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
                .andExpect(status().isOk());
        placePickup(customer, "TOGGLE", "WEB").andExpect(status().isBadRequest());
        mockMvc.perform(put("/promotions/codes/" + id).header("Authorization", bearer(manager))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"TOGGLE\",\"discountType\":\"FLAT\",\"discountValue\":7,\"active\":true}"))
                .andExpect(status().isOk());
        JsonNode order = json(placePickup(customer, "TOGGLE", "WEB").andExpect(status().isCreated()));
        assertThat(order.get("promoDiscount").decimalValue()).isEqualByComparingTo("7.00");
        assertThat(auditLogRepository.findAll().stream()
                .filter(log -> log.getAction() == com.restaurantmanager.core.common.AuditAction.PROMO_CODE_CHANGED)
                .count()).isEqualTo(3);

        mockMvc.perform(post("/promotions/apply").header("Authorization", bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isGone());
    }

    private ResultActions createCode(String body) throws Exception {
        return mockMvc.perform(post("/promotions/codes").header("Authorization", bearer(manager))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions placePickup(UserEntity who, String code, String channel) throws Exception {
        return mockMvc.perform(post("/orders").header("Authorization", bearer(who)).header("X-Client-Channel", channel)
                .contentType(MediaType.APPLICATION_JSON).content(pickupBody(code)));
    }

    private String pickupBody(String code) {
        return "{\"type\":\"PICKUP\",\"promoCode\":\"%s\",\"items\":%s}".formatted(code, items());
    }

    private String items() {
        return "[{\"menuItemId\":\"%s\",\"quantity\":1},{\"menuItemId\":\"%s\",\"quantity\":2}]".formatted(jollof.getId(), soda.getId());
    }

    private String bearer(UserEntity user) {
        return "Bearer " + accessToken(user);
    }

    private JsonNode json(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private CategoryEntity category(String name) {
        CategoryEntity category = new CategoryEntity();
        category.setName(name);
        category.setDisplayOrder(1);
        category.setActive(true);
        return categoryRepository.save(category);
    }

    private MenuItemEntity dish(CategoryEntity category, String name, String price) {
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(category);
        item.setName(name);
        item.setPrice(new BigDecimal(price));
        item.setAvailable(true);
        item.setActive(true);
        return menuItemRepository.save(item);
    }
}
