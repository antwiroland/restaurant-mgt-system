package com.restaurantmanager.core.table.access;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Scanning an occupied table's QR code: the guest sees its orders only after entering the phone number on them. */
class TableGuestAccessIntegrationTest extends BaseIntegrationTest {
    private static final String AMA = "0244000111";
    private static final String STRANGER = "0244999888";

    private MenuItemEntity jollof;
    private UserEntity cashier;
    private UserEntity manager;

    @BeforeEach
    void setUpData() {
        jollof = menuItem();
        cashier = createUser("Cashier", "+233300000401", "cashier-access@x.com", "secret123", Role.CASHIER);
        manager = createUser("Manager", "+233300000402", "manager-access@x.com", "secret123", Role.MANAGER);
    }

    // 1, 10. A free table: any phone number starts a new session and the guest orders as before
    @Test
    void availableTable_phoneStartsANewSession_andOrderingWorks() throws Exception {
        RestaurantTableEntity table = table("A1");
        scan(table).andExpect(jsonPath("$.requiresVerification").value(false));

        JsonNode grant = verify(table, AMA).andExpect(status().isOk()).andReturn().getResponse().getContentAsString().transform(this::json);
        assertThat(grant.get("joinedExistingSession").asBoolean()).isFalse();
        assertThat(grant.get("tableNumber").asText()).isEqualTo("A1");
        assertThat(grant.toString()).doesNotContain("0244000111", "244000111");
        String token = grant.get("accessToken").asText();

        order(table, token, AMA).andExpect(status().isCreated());
        tracking(table, token).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        // the table is now occupied for anyone else who scans it
        scan(table).andExpect(jsonPath("$.requiresVerification").value(true));
    }

    // 2, 7. Occupied: nothing is shown and nothing can be done without verifying
    @Test
    void occupiedTable_withoutVerification_showsNothing() throws Exception {
        RestaurantTableEntity table = table("A2");
        UUID orderId = seatParty(table, AMA);
        String qr = table.getQrToken();

        for (String path : new String[]{
                "/orders/public/dine-in/tables/" + qr + "/tracking",
                "/orders/public/dine-in/tables/" + qr + "/bill",
                "/tables/public/" + qr + "/requests",
                "/dining/public/tables/" + qr,
                "/orders/public/dine-in/tables/" + qr + "/orders/" + orderId + "/splits",
                "/orders/public/dine-in/tables/" + qr + "/orders/" + orderId + "/rating"}) {
            mockMvc.perform(get(path)).andExpect(status().isForbidden());
            mockMvc.perform(get(path).with(tableGuest("made-up-token"))).andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/tables/public/" + qr + "/requests").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"CALL_WAITER\"}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/dining/public/tables/" + qr + "/request-next-course").contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/orders/public/dine-in").contentType(MediaType.APPLICATION_JSON)
                .content(orderBody(table, STRANGER))).andExpect(status().isForbidden());
        // the scan says only that verification is needed
        String scan = scan(table).andExpect(jsonPath("$.requiresVerification").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(scan).doesNotContain("0244000111", "244000111", orderId.toString());
    }

    // 3, 5, 6. The right number (in any Ghana format) opens the session; the guest keeps using it
    @Test
    void correctPhoneInAnotherFormat_joinsTheExistingSession() throws Exception {
        RestaurantTableEntity table = table("A3");
        seatParty(table, AMA);

        JsonNode grant = json(verify(table, "+233 24 400 0111").andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(grant.get("joinedExistingSession").asBoolean()).isTrue();
        String token = grant.get("accessToken").asText();
        // the same with 233… and with no leading zero
        verify(table, "233244000111").andExpect(status().isOk());
        verify(table, "244000111").andExpect(status().isOk());

        tracking(table, token).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        // refreshing the page reuses the same token
        tracking(table, token).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        bill(table, token).andExpect(status().isOk()).andExpect(jsonPath("$.totalOrdered").value(40.0));

        // continue ordering, call the waiter, ask for the bill: all in the same session
        order(table, token, "+233244000111").andExpect(status().isCreated());
        bill(table, token).andExpect(jsonPath("$.activeOrderCount").value(2)).andExpect(jsonPath("$.totalOrdered").value(80.0));
        for (String type : new String[]{"CALL_WAITER", "BILL"}) {
            mockMvc.perform(post("/tables/public/" + table.getQrToken() + "/requests").with(tableGuest(token))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"" + type + "\"}")).andExpect(status().isCreated());
        }
        mockMvc.perform(get("/dining/public/tables/" + table.getQrToken()).with(tableGuest(token))).andExpect(status().isOk());
        // the verified guest orders under their own number only
        order(table, token, STRANGER).andExpect(status().isForbidden());
    }

    // 4. A wrong or partial number gets the same generic message and nothing else
    @Test
    void wrongOrPartialPhone_isRefusedWithTheGenericMessage() throws Exception {
        RestaurantTableEntity table = table("A4");
        seatParty(table, AMA);

        for (String attempt : new String[]{STRANGER, "0244000112"}) {
            String body = verify(table, attempt).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value("Table Occupied. Please scan a different table."))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("0244000111", "244000111", "accessToken");
        }
        // fragments of the right number are not valid phone numbers at all
        verify(table, "000111").andExpect(status().isBadRequest());
        verify(table, "").andExpect(status().isBadRequest());
    }

    @Test
    void repeatedWrongNumbers_areLimited() throws Exception {
        RestaurantTableEntity table = table("A5");
        seatParty(table, AMA);
        for (int i = 0; i < 5; i++) {
            verify(table, "02440009" + (10 + i)).andExpect(status().isForbidden());
        }
        verify(table, STRANGER).andExpect(status().isTooManyRequests());
        verify(table, AMA).andExpect(status().isTooManyRequests()); // even the right number, until the window passes
    }

    // Pressing Continue again from a device that already has access must not pile up grants or start anything new
    @Test
    void repeatedCheckFromADeviceWithAccess_reusesItsGrant() throws Exception {
        RestaurantTableEntity table = table("A5b");
        String first = json(verify(table, AMA).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("accessToken").asText();
        long grants = tableGuestAccessRepository.count();

        for (int i = 0; i < 3; i++) {
            String again = json(mockMvc.perform(post("/tables/public/" + table.getQrToken() + "/access")
                            .header(TableGuestAccessService.HEADER, first)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"+233244000111\"}"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("accessToken").asText();
            assertThat(again).isEqualTo(first);
        }
        assertThat(tableGuestAccessRepository.count()).isEqualTo(grants);
        // a different number from the same device is a new check, with its own grant
        String other = json(mockMvc.perform(post("/tables/public/" + table.getQrToken() + "/access")
                        .header(TableGuestAccessService.HEADER, first)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"0244000222\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("accessToken").asText();
        assertThat(other).isNotEqualTo(first);
        // nothing was ordered: verifying never creates orders
        tracking(table, first).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    // 8. Tokens and orders cannot be moved to another table
    @Test
    void anotherTablesTokenOrOrder_isRefused() throws Exception {
        RestaurantTableEntity mine = table("A6");
        RestaurantTableEntity theirs = table("A7");
        seatParty(theirs, AMA);
        UUID theirOrder = orderRepository.findAll().stream()
                .filter(o -> o.getTable() != null && o.getTable().getId().equals(theirs.getId())).findFirst().orElseThrow().getId();
        String myToken = tableAccess(mine.getQrToken(), STRANGER);

        // my token on their table
        tracking(theirs, myToken).andExpect(status().isForbidden());
        bill(theirs, myToken).andExpect(status().isForbidden());
        // their order through my table
        mockMvc.perform(get("/orders/public/dine-in/tables/" + mine.getQrToken() + "/orders/" + theirOrder + "/splits")
                .with(tableGuest(myToken))).andExpect(status().isNotFound());
        mockMvc.perform(post("/orders/public/dine-in/tables/" + mine.getQrToken() + "/orders/" + theirOrder + "/pay")
                .with(tableGuest(myToken)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"momoPhone\":\"0244999888\",\"idempotencyKey\":\"x-1\"}")).andExpect(status().isNotFound());
        // ordering to their table with my token
        mockMvc.perform(post("/orders/public/dine-in").with(tableGuest(myToken)).contentType(MediaType.APPLICATION_JSON)
                .content(orderBody(theirs, STRANGER))).andExpect(status().isForbidden());
    }

    // 9, 10. A closed session cannot be reopened; the next party starts fresh and sees only their own orders
    @Test
    void closedSession_isNotReopened_andTheNextPartyStartsFresh() throws Exception {
        RestaurantTableEntity table = table("A8");
        String amaToken = tableAccess(table.getQrToken(), AMA);
        order(table, amaToken, AMA).andExpect(status().isCreated());

        // staff free the table: Ama's session is over
        mockMvc.perform(patch("/tables/" + table.getId() + "/status").header("Authorization", "Bearer " + accessToken(manager))
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"AVAILABLE\"}")).andExpect(status().isOk());
        tracking(table, amaToken).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        scan(table).andExpect(jsonPath("$.requiresVerification").value(false));
        // scanning again with the old number shows nothing of the old orders either
        String again = tableAccess(table.getQrToken(), AMA);
        tracking(table, again).andExpect(jsonPath("$.length()").value(0));
        bill(table, again).andExpect(jsonPath("$.activeOrderCount").value(0));

        // a new party orders
        String kofi = tableAccess(table.getQrToken(), "0207000222");
        order(table, kofi, "0207000222").andExpect(status().isCreated());
        tracking(table, kofi).andExpect(jsonPath("$.length()").value(1));
        bill(table, kofi).andExpect(jsonPath("$.totalOrdered").value(40.0));
        // and the previous party's tokens no longer open the table
        tracking(table, amaToken).andExpect(status().isForbidden());
        tracking(table, again).andExpect(status().isForbidden());
        verify(table, AMA).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(TableGuestAccessService.OCCUPIED));
    }

    @Test
    void expiredOrRevokedAccess_isRefused() throws Exception {
        RestaurantTableEntity table = table("A9");
        String token = tableAccess(table.getQrToken(), AMA);
        order(table, token, AMA).andExpect(status().isCreated());

        TableGuestAccessEntity grant = tableGuestAccessRepository.findAll().get(0);
        grant.setExpiresAt(Instant.now().minusSeconds(5));
        tableGuestAccessRepository.save(grant);
        tracking(table, token).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(TableGuestAccessService.VERIFY_FIRST));

        String fresh = tableAccess(table.getQrToken(), AMA);
        tracking(table, fresh).andExpect(status().isOk());
        TableGuestAccessEntity second = tableGuestAccessRepository.findAll().stream()
                .filter(g -> g.getExpiresAt().isAfter(Instant.now())).findFirst().orElseThrow();
        second.setRevokedAt(Instant.now());
        tableGuestAccessRepository.save(second);
        tracking(table, fresh).andExpect(status().isForbidden());
        // only hashes are stored
        assertThat(tableGuestAccessRepository.findAll()).allSatisfy(g -> {
            assertThat(g.getTokenHash()).isNotEqualTo(token).isNotEqualTo(fresh);
            assertThat(g.getPhoneHash()).doesNotContain("244000111");
        });
    }

    @Test
    void signedInCustomer_cannotOrderIntoAnotherPartysTable() throws Exception {
        RestaurantTableEntity table = table("A10");
        seatParty(table, AMA);
        UserEntity stranger = createUser("Yaw", "+233244999888", "yaw-access@x.com", "secret123", Role.CUSTOMER);
        UserEntity ama = createUser("Ama", "+233244000111", "ama-access@x.com", "secret123", Role.CUSTOMER);
        String byToken = customerOrderBody("\"tableToken\":\"" + table.getQrToken() + "\"");

        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(stranger))
                        .contentType(MediaType.APPLICATION_JSON).content(byToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(TableGuestAccessService.OCCUPIED));
        // a bare table id from the app is not trusted
        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(stranger))
                        .contentType(MediaType.APPLICATION_JSON).content(customerOrderBody("\"tableId\":\"" + table.getId() + "\"")))
                .andExpect(status().isBadRequest());
        // the party's own member (account phone on the session) may add to it
        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(ama))
                        .contentType(MediaType.APPLICATION_JSON).content(byToken))
                .andExpect(status().isCreated());
        // staff are not affected
        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(customerOrderBody("\"tableId\":\"" + table.getId() + "\"")))
                .andExpect(status().isCreated());
    }

    // ------------------------------------------------------------ helpers

    /** A guest party sits at the table and orders under {@code phone}; returns the order id. */
    private UUID seatParty(RestaurantTableEntity table, String phone) throws Exception {
        String token = tableAccess(table.getQrToken(), phone);
        return UUID.fromString(json(order(table, token, phone).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText());
    }

    private ResultActions scan(RestaurantTableEntity table) throws Exception {
        return mockMvc.perform(post("/tables/scan").contentType(MediaType.APPLICATION_JSON)
                .content("{\"qrToken\":\"" + table.getQrToken() + "\"}")).andExpect(status().isOk());
    }

    private ResultActions verify(RestaurantTableEntity table, String phone) throws Exception {
        return mockMvc.perform(post("/tables/public/" + table.getQrToken() + "/access").contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + phone + "\"}"));
    }

    private ResultActions order(RestaurantTableEntity table, String token, String phone) throws Exception {
        return mockMvc.perform(post("/orders/public/dine-in").with(tableGuest(token)).contentType(MediaType.APPLICATION_JSON)
                .content(orderBody(table, phone)));
    }

    private ResultActions tracking(RestaurantTableEntity table, String token) throws Exception {
        return mockMvc.perform(get("/orders/public/dine-in/tables/" + table.getQrToken() + "/tracking").with(tableGuest(token)));
    }

    private ResultActions bill(RestaurantTableEntity table, String token) throws Exception {
        return mockMvc.perform(get("/orders/public/dine-in/tables/" + table.getQrToken() + "/bill").with(tableGuest(token)));
    }

    private String orderBody(RestaurantTableEntity table, String phone) {
        return "{\"tableToken\":\"" + table.getQrToken() + "\",\"guestName\":\"Guest\",\"guestPhone\":\"" + phone + "\","
                + "\"items\":[{\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":1}]}";
    }

    private String customerOrderBody(String tableField) {
        return "{\"type\":\"DINE_IN\"," + tableField + ",\"items\":[{\"menuItemId\":\"" + jollof.getId() + "\",\"quantity\":1}]}";
    }

    private JsonNode json(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (java.io.IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private RestaurantTableEntity table(String number) {
        RestaurantTableEntity table = new RestaurantTableEntity();
        table.setNumber(number);
        table.setCapacity(4);
        table.setZone("Main");
        table.setStatus(TableStatus.AVAILABLE);
        table.setQrToken(number.toLowerCase() + "-" + UUID.randomUUID());
        return restaurantTableRepository.save(table);
    }

    private MenuItemEntity menuItem() {
        CategoryEntity category = new CategoryEntity();
        category.setName("Access-" + UUID.randomUUID());
        category.setDisplayOrder(1);
        category.setActive(true);
        CategoryEntity savedCategory = categoryRepository.save(category);
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(savedCategory);
        item.setName("Jollof");
        item.setPrice(new BigDecimal("40.00"));
        item.setAvailable(true);
        item.setActive(true);
        return menuItemRepository.save(item);
    }
}
