package com.restaurantmanager.core.order;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.notification.sms.SmsGateway;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserEntity;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 5: tracking codes for pickup and delivery orders. */
class OrderTrackingIntegrationTest extends BaseIntegrationTest {
    private static final Pattern OTP = Pattern.compile("code is (\\d{6})");
    private static final String PHONE = "+233240000101";

    @MockBean
    private SmsGateway smsGateway;

    private UserEntity customer;
    private UserEntity cashier;
    private MenuItemEntity dish;

    @BeforeEach
    void setUp() {
        reset(smsGateway);
        customer = createUser("Akua", PHONE, "akua@x.com", "secret123", Role.CUSTOMER);
        cashier = createUser("Cash", "+233240000102", "cash@x.com", "secret123", Role.CASHIER);
        dish = menuItem();
    }

    @Test
    void pickupOrderGetsATrackingCode_visibleToOwnerAndStaff_butDineInDoesNot() throws Exception {
        JsonNode order = placePickup();
        String code = order.get("trackingCode").asText();
        assertThat(code).matches("TRK-[0-9A-Z]{4}-[0-9A-Z]{4}");

        mockMvc.perform(get("/orders/" + order.get("id").asText()).header("Authorization", "Bearer " + accessToken(cashier)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingCode").value(code));

        RestaurantTableEntity table = new RestaurantTableEntity();
        table.setNumber("TT-1");
        table.setCapacity(2);
        table.setZone("Main");
        table.setStatus(TableStatus.AVAILABLE);
        table.setQrToken("TT-1-token");
        table = restaurantTableRepository.save(table);
        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DINE_IN\",\"tableId\":\"" + table.getId() + "\",\"items\":" + items() + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trackingCode").doesNotExist());
    }

    @Test
    void publicTrackingShowsProgressWithoutPersonalDetails_andFollowsStatusChanges() throws Exception {
        JsonNode order = placePickup();
        String code = order.get("trackingCode").asText();

        mockMvc.perform(track(code.toLowerCase(), null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PICKUP"))
                .andExpect(jsonPath("$.progress.stage").value("ORDER_CONFIRMED"))
                .andExpect(jsonPath("$.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.items[0].name").value("Kelewele"))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.verificationPhoneMasked").value("•••• 0101"))
                .andExpect(jsonPath("$.details").doesNotExist())
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.pickupCode").doesNotExist())
                .andExpect(jsonPath("$.customerPhone").doesNotExist());

        // Pickup orders only go to the kitchen once paid.
        mockMvc.perform(post("/payments/initiate").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + order.get("id").asText() + "\",\"method\":\"CASH\",\"idempotencyKey\":\"cash-"
                                + order.get("id").asText() + "\",\"amountTendered\":" + order.get("total").asText() + "}"))
                .andExpect(status().isCreated());
        // Paying confirms a pickup order.
        mockMvc.perform(track(code, null))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.progress.stage").value("PAYMENT_CONFIRMED"));
        mockMvc.perform(patch("/orders/" + order.get("id").asText() + "/status")
                        .header("Authorization", "Bearer " + accessToken(createUser("Chef", "+233300000591", null, "secret123", Role.CHEF)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PREPARING\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(track(code, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PREPARING"))
                .andExpect(jsonPath("$.progress.stage").value("PREPARING"));
    }

    @Test
    void unknownCodesGetAUniform404() throws Exception {
        placePickup();
        mockMvc.perform(track("TRK-0000-0000", null)).andExpect(status().isNotFound());
        mockMvc.perform(track("nonsense", null)).andExpect(status().isNotFound());
    }

    @Test
    void smsVerificationUnlocksPrivateDetailsForThatOrderOnly() throws Exception {
        JsonNode order = placePickup();
        String code = order.get("trackingCode").asText();
        JsonNode other = placePickup();

        mockMvc.perform(post("/orders/public/track/verify/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneMasked").value("•••• 0101"));
        ArgumentCaptor<String> sms = ArgumentCaptor.forClass(String.class);
        verify(smsGateway).send(eq(PHONE), sms.capture());
        Matcher m = OTP.matcher(sms.getValue());
        assertThat(m.find()).isTrue();

        mockMvc.perform(post("/orders/public/track/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"otp\":\"000000\"}"))
                .andExpect(status().isBadRequest());

        String grant = mockMvc.perform(post("/orders/public/track/verify").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"otp\":\"" + m.group(1) + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(grant).get("accessToken").asText();

        mockMvc.perform(track(code, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.details.customerName").value("Akua"))
                .andExpect(jsonPath("$.details.pickupCode").value(order.get("pickupCode").asText()));

        // The token is bound to its order.
        mockMvc.perform(track(other.get("trackingCode").asText(), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.details").doesNotExist());
        // A tampered token is ignored.
        mockMvc.perform(track(code, token.substring(0, token.length() - 2) + "00"))
                .andExpect(jsonPath("$.verified").value(false));
    }

    @Test
    void cancelledOrderShowsCancelled() throws Exception {
        JsonNode order = placePickup();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/orders/" + order.get("id").asText())
                        .header("Authorization", "Bearer " + accessToken(customer)))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isLessThan(300));
        mockMvc.perform(track(order.get("trackingCode").asText(), null))
                .andExpect(jsonPath("$.progress.stage").value("CANCELLED"));
    }

    private org.springframework.test.web.servlet.RequestBuilder track(String code, String token) {
        String body = token == null ? "{\"code\":\"" + code + "\"}" : "{\"code\":\"" + code + "\",\"accessToken\":\"" + token + "\"}";
        return post("/orders/public/track").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode placePickup() throws Exception {
        String body = mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"items\":" + items() + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private String items() {
        return "[{\"menuItemId\":\"" + dish.getId() + "\",\"quantity\":2}]";
    }

    private MenuItemEntity menuItem() {
        CategoryEntity category = new CategoryEntity();
        category.setName("Track-" + System.nanoTime());
        category.setDisplayOrder(1);
        category.setActive(true);
        category = categoryRepository.save(category);
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(category);
        item.setName("Kelewele");
        item.setPrice(new BigDecimal("15.00"));
        item.setAvailable(true);
        item.setActive(true);
        return menuItemRepository.save(item);
    }
}
