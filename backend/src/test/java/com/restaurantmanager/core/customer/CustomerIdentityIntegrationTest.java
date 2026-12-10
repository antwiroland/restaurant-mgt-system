package com.restaurantmanager.core.customer;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.notification.sms.SmsGateway;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.reservation.ReservationEntity;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 2: one customer identity across web, mobile and POS, keyed on the SMS-verified phone. */
class CustomerIdentityIntegrationTest extends BaseIntegrationTest {
    private static final Pattern CODE = Pattern.compile("code is (\\d{6})");
    private static final String PHONE = "+233240000077";

    @MockBean
    private SmsGateway smsGateway;

    @BeforeEach
    void resetSms() {
        reset(smsGateway);
    }

    @Test
    void guestCheckoutOtp_createsPasswordlessCustomer_andWebOrderShowsInTheirHistory() throws Exception {
        String code = requestCode("024 000 0077", "CHECKOUT");

        String body = mockMvc.perform(post("/auth/otp/checkout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0240000077\",\"code\":\"" + code + "\",\"name\":\"Ama Guest\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andReturn().getResponse().getContentAsString();
        String access = objectMapper.readTree(body).get("accessToken").asText();

        UserEntity created = userRepository.findByPhone(PHONE).orElseThrow();
        assertThat(created.getName()).isEqualTo("Ama Guest");
        assertThat(created.getPhoneVerifiedAt()).isNotNull();

        MenuItemEntity dish = menuItem("Jollof", "40.00");
        String orderBody = mockMvc.perform(post("/orders")
                        .header("Authorization", "Bearer " + access)
                        .header(OrderChannel.HEADER, "WEB")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"items\":[{\"menuItemId\":\"" + dish.getId() + "\",\"quantity\":1}]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("WEB"))
                .andExpect(jsonPath("$.customerPhone").value(PHONE))
                .andExpect(jsonPath("$.customerName").value("Ama Guest"))
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(objectMapper.readTree(orderBody).get("id").asText());

        // Later the same person signs in on the mobile app with an SMS code and sees the web order.
        String loginCode = requestCode(PHONE, "LOGIN");
        String mobileBody = mockMvc.perform(post("/auth/otp/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"" + loginCode + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String mobileAccess = objectMapper.readTree(mobileBody).get("accessToken").asText();
        mockMvc.perform(get("/orders").header("Authorization", "Bearer " + mobileAccess))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(orderId.toString()));
    }

    @Test
    void ordersWithoutChannelHeader_fromCustomers_areMobile_andFromStaff_arePos() throws Exception {
        UserEntity customer = createUser("Kofi", "+233240000078", "kofi@x.com", "secret123", Role.CUSTOMER);
        UserEntity cashier = createUser("Cash", "+233240000079", "cash@x.com", "secret123", Role.CASHIER);
        MenuItemEntity dish = menuItem("Waakye", "30.00");
        String items = "[{\"menuItemId\":\"" + dish.getId() + "\",\"quantity\":1}]";

        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"items\":" + items + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("MOBILE"));

        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(cashier))
                        .header(OrderChannel.HEADER, "WEB") // ignored for staff
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"customerName\":\"Walk-in\",\"customerPhone\":\"0550000001\",\"items\":" + items + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel").value("POS"))
                .andExpect(jsonPath("$.customerPhone").value("+233550000001"))
                .andExpect(jsonPath("$.customerUserId").doesNotExist());
    }

    @Test
    void posOrderWithUnprovenPhone_isClaimedOnlyWhenTheOwnerVerifiesBySms() throws Exception {
        UserEntity cashier = createUser("Cash", "+233240000080", "cash2@x.com", "secret123", Role.CASHIER);
        MenuItemEntity dish = menuItem("Banku", "35.00");
        mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"customerPhone\":\"0240000077\",\"items\":[{\"menuItemId\":\""
                                + dish.getId() + "\",\"quantity\":2}]}"))
                .andExpect(status().isCreated());

        // An account registered WITHOUT SMS verification must not see it, even with the same number.
        UserEntity unverified = createUser("Someone", PHONE, "someone@x.com", "secret123", Role.CUSTOMER);
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk());
        assertThat(orderRepository.findAll()).allSatisfy(o -> assertThat(o.getCustomerUserId()).isNull());

        // Proving the phone by SMS claims it.
        String code = requestCode(PHONE, "LOGIN");
        mockMvc.perform(post("/auth/otp/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk());
        OrderEntity claimed = orderRepository.findAll().get(0);
        assertThat(claimed.getCustomerUserId()).isEqualTo(unverified.getId());
    }

    @Test
    void guestReservation_isStoredInE164_andClaimedByTheVerifiedOwner() throws Exception {
        RestaurantTableEntity table = table("CI-1");
        mockMvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tableId\":\"" + table.getId() + "\",\"customerName\":\"Ama\",\"customerPhone\":\"024-000-0077\","
                                + "\"partySize\":2,\"reservedAt\":\"" + Instant.now().plusSeconds(86_400) + "\"}"))
                .andExpect(status().isCreated());
        ReservationEntity saved = reservationRepository.findAll().get(0);
        assertThat(saved.getCustomerPhone()).isEqualTo(PHONE);
        assertThat(saved.getCustomerUserId()).isNull();

        String code = requestCode(PHONE, "CHECKOUT");
        String body = mockMvc.perform(post("/auth/otp/checkout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String access = objectMapper.readTree(body).get("accessToken").asText();

        mockMvc.perform(get("/reservations/mine").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(saved.getId().toString()));
    }

    @Test
    void checkoutOtp_forAStaffNumber_isRefused() throws Exception {
        createUser("Manager", PHONE, "mgr@x.com", "secret123", Role.MANAGER);
        String code = requestCode(PHONE, "CHECKOUT");
        mockMvc.perform(post("/auth/otp/checkout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void checkoutOtp_withWrongCode_doesNotCreateAnAccount() throws Exception {
        requestCode(PHONE, "CHECKOUT");
        mockMvc.perform(post("/auth/otp/checkout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + PHONE + "\",\"code\":\"000000\"}"))
                .andExpect(status().isBadRequest());
        assertThat(userRepository.findByPhone(PHONE)).isEmpty();
    }

    @Test
    void passwordLogin_acceptsLocalFormatForE164Account() throws Exception {
        createUser("Esi", PHONE, "esi@x.com", "secret123", Role.CUSTOMER);
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"0240000077\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk());
    }

    private String requestCode(String phone, String purpose) throws Exception {
        clearInvocations(smsGateway);
        otpChallengeRepository.deleteAll(); // skip the resend cooldown between two codes in one test
        mockMvc.perform(post("/auth/otp/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\",\"purpose\":\"" + purpose + "\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(smsGateway).send(eq(PHONE), message.capture());
        Matcher matcher = CODE.matcher(message.getValue());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private MenuItemEntity menuItem(String name, String price) {
        CategoryEntity category = new CategoryEntity();
        category.setName("CI-" + name + "-" + System.nanoTime());
        category.setDisplayOrder(1);
        category.setActive(true);
        CategoryEntity savedCategory = categoryRepository.save(category);
        MenuItemEntity item = new MenuItemEntity();
        item.setCategory(savedCategory);
        item.setName(name);
        item.setPrice(new BigDecimal(price));
        item.setAvailable(true);
        item.setActive(true);
        return menuItemRepository.save(item);
    }

    private RestaurantTableEntity table(String number) {
        RestaurantTableEntity table = new RestaurantTableEntity();
        table.setNumber(number);
        table.setCapacity(4);
        table.setZone("Main");
        table.setStatus(TableStatus.AVAILABLE);
        table.setQrToken(number + "-token");
        return restaurantTableRepository.save(table);
    }
}
