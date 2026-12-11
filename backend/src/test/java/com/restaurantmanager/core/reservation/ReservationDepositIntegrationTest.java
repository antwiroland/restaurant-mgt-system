package com.restaurantmanager.core.reservation;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.config.PaymentProps;
import com.restaurantmanager.core.menu.CategoryEntity;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.payment.PaymentEntity;
import com.restaurantmanager.core.payment.PaymentMethod;
import com.restaurantmanager.core.payment.PaymentStatus;
import com.restaurantmanager.core.reservation.deposit.DepositStatus;
import com.restaurantmanager.core.reservation.deposit.ReservationLedgerEntity.EntryType;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.FeeType;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.PaymentMode;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.ShortfallPolicy;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.boot.test.mock.mockito.SpyBean;
import com.restaurantmanager.core.payment.PaystackClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 3: reservation deposits, cancellation and no-show fees. */
class ReservationDepositIntegrationTest extends BaseIntegrationTest {
    @SpyBean
    private PaystackClient paystackClient;
    private static final long HOUR = 3600;

    @Autowired
    private PaymentProps paymentProps;
    @Autowired
    private ReservationService reservationService;

    @Test
    void noPolicy_bookingIsUnchanged() throws Exception {
        JsonNode created = book("DP-0", Instant.now().plusSeconds(48 * HOUR), 2);
        assertThat(created.get("status").asText()).isEqualTo("PENDING");
        assertThat(created.get("depositStatus").asText()).isEqualTo("NONE");
        assertThat(created.get("depositRequired").decimalValue()).isZero();
    }

    @Test
    void requiredDeposit_holdsBookingUntilPaid_thenConfirmsOnce() throws Exception {
        policy(PaymentMode.REQUIRED, "50.00", FeeType.NONE, "0", FeeType.NONE, "0");
        JsonNode created = book("DP-1", Instant.now().plusSeconds(48 * HOUR), 2);
        assertThat(created.get("status").asText()).isEqualTo("PENDING_PAYMENT");
        assertThat(created.get("depositRequired").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(created.get("paymentDueBy").isNull()).isFalse();
        String code = created.get("manageCode").asText();

        // The guest sees the deposit and the policy with the code.
        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.9.0.1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deposit.status").value("DUE"))
                .andExpect(jsonPath("$.deposit.policy").isNotEmpty());

        // Cash only at the counter.
        mockMvc.perform(post("/reservations/lookup/deposit/pay").header("X-Forwarded-For", "10.9.0.1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"method\":\"CASH\"}"))
                .andExpect(status().isBadRequest());

        String reference = payOnline(code);
        String payload = webhook(reference, "evt-dp1");
        sendWebhook(payload);
        sendWebhook(payload); // replay is harmless

        ReservationEntity stored = reservationRepository.findAll().get(0);
        assertThat(stored.getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
        assertThat(stored.getDepositStatus()).isEqualTo(DepositStatus.PAID);
        assertThat(stored.getPaymentDueBy()).isNull();
        assertThat(ledger(stored, EntryType.DEPOSIT_RECEIVED)).hasSize(1);

        // A deposit payment is not an order payment: customers cannot open it, and paying again is refused.
        PaymentEntity deposit = paymentRepository.findByReservationIdOrderByCreatedAtDesc(stored.getId()).get(0);
        assertThat(deposit.getOrder()).isNull();
        UserEntity someone = createUser("Other", "+233240000301", "o@x.com", "secret123", Role.CUSTOMER);
        mockMvc.perform(get("/payments/" + deposit.getId()).header("Authorization", "Bearer " + accessToken(someone)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/reservations/lookup/deposit/pay").header("X-Forwarded-For", "10.9.0.1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"method\":\"CARD\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void unpaidBooking_isReleasedAfterTheHold_andLateMoneyIsRefunded() throws Exception {
        policy(PaymentMode.REQUIRED, "40.00", FeeType.NONE, "0", FeeType.NONE, "0");
        JsonNode created = book("DP-2", Instant.now().plusSeconds(48 * HOUR), 2);
        String reference = payOnline(created.get("manageCode").asText());

        ReservationEntity stored = reservationRepository.findAll().get(0);
        stored.setPaymentDueBy(Instant.now().minusSeconds(60));
        reservationRepository.save(stored);
        assertThat(reservationService.releaseUnpaid(Instant.now())).isEqualTo(1);

        stored = reservationRepository.findById(stored.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(ReservationStatus.CANCELLED);
        assertThat(stored.getCancelledVia()).isEqualTo("PAYMENT_TIMEOUT");
        assertThat(paymentRepository.findByReservationIdOrderByCreatedAtDesc(stored.getId()).get(0).getStatus())
                .isEqualTo(PaymentStatus.VOIDED);

        // The table is free again for the same slot.
        book("DP-2", created.get("reservedAt").asText(), 2, false);

        // Money that still arrives for the released booking goes straight back.
        PaymentEntity late = paymentRepository.findByReservationIdOrderByCreatedAtDesc(stored.getId()).get(0);
        late.setStatus(PaymentStatus.PENDING);
        paymentRepository.save(late);
        sendWebhook(webhook(reference, "evt-dp2"));
        stored = reservationRepository.findById(stored.getId()).orElseThrow();
        assertThat(stored.getDepositStatus()).isEqualTo(DepositStatus.REFUNDED);
        assertThat(total(stored, EntryType.DEPOSIT_REFUNDED)).isEqualByComparingTo("40.00");
    }

    @Test
    void cancelInsideTheFreeWindow_refundsInFull() throws Exception {
        policy(PaymentMode.REQUIRED, "50.00", FeeType.PERCENT_OF_DEPOSIT, "50", FeeType.NONE, "0");
        JsonNode created = book("DP-3", Instant.now().plusSeconds(48 * HOUR), 2);
        String code = created.get("manageCode").asText();
        sendWebhook(webhook(payOnline(code), "evt-dp3"));

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.9.0.3")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.deposit.status").value("REFUNDED"))
                .andExpect(jsonPath("$.deposit.refunded").value(50.00));
        assertThat(paymentRefundRepository.findAll()).hasSize(1);
    }

    @Test
    void providerRefusingTheRefund_stillCancels_andLeavesARefundDueForStaff() throws Exception {
        policy(PaymentMode.REQUIRED, "50.00", FeeType.PERCENT_OF_DEPOSIT, "50", FeeType.NONE, "0");
        JsonNode created = book("DP-9", Instant.now().plusSeconds(48 * HOUR), 2);
        String code = created.get("manageCode").asText();
        sendWebhook(webhook(payOnline(code), "evt-dp9"));
        org.mockito.Mockito.doReturn(new PaystackClient.RefundResult(null, "failed", "Insufficient balance"))
                .when(paystackClient).refund(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.9.0.9")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.deposit.refundDue").value(true))
                .andExpect(jsonPath("$.deposit.refunded").value(0));
        assertThat(paymentRefundRepository.findAll()).isEmpty();
        UUID id = UUID.fromString(created.get("id").asText());

        // Staff retry: while the provider still refuses, they see why.
        UserEntity manager = createUser("Mgr9", "+233240000309", "m9@x.com", "secret123", Role.MANAGER);
        mockMvc.perform(post("/reservations/" + id + "/deposit/refund").header("Authorization", "Bearer " + accessToken(manager)))
                .andExpect(status().isBadGateway());

        // Once the provider takes it, the money goes back.
        org.mockito.Mockito.reset(paystackClient);
        mockMvc.perform(post("/reservations/" + id + "/deposit/refund").header("Authorization", "Bearer " + accessToken(manager)))
                .andExpect(status().isOk());
        assertThat(reservationRepository.findById(id).orElseThrow().getDepositStatus()).isEqualTo(DepositStatus.REFUNDED);
        assertThat(paymentRefundRepository.findAll()).hasSize(1);
    }

    @Test
    void lateCancel_keepsTheFee_andRefundsTheRest() throws Exception {
        policy(PaymentMode.REQUIRED, "50.00", FeeType.PERCENT_OF_DEPOSIT, "40", FeeType.NONE, "0");
        JsonNode created = book("DP-4", Instant.now().plusSeconds(2 * HOUR), 2);
        String code = created.get("manageCode").asText();
        sendWebhook(webhook(payOnline(code), "evt-dp4"));

        // The guest is told the cost before cancelling.
        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.9.0.4")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(jsonPath("$.deposit.ifCancelledNow.free").value(false))
                .andExpect(jsonPath("$.deposit.ifCancelledNow.kept").value(20.00))
                .andExpect(jsonPath("$.deposit.ifCancelledNow.refund").value(30.00));

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.9.0.4")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deposit.status").value("PARTIALLY_REFUNDED"))
                .andExpect(jsonPath("$.deposit.retained").value(20.00))
                .andExpect(jsonPath("$.deposit.refunded").value(30.00));
    }

    @Test
    void noShow_feeAboveTheDeposit_isRecordedAsOwed_unlessWaived() throws Exception {
        ReservationPaymentSettingsEntity s = policy(PaymentMode.REQUIRED, "50.00", FeeType.NONE, "0", FeeType.FIXED, "80.00");
        s.setShortfallPolicy(ShortfallPolicy.RECORD_OUTSTANDING);
        reservationPaymentSettingsRepository.save(s);
        UserEntity manager = createUser("Mgr", "+233240000302", "m@x.com", "secret123", Role.MANAGER);

        JsonNode first = book("DP-5", Instant.now().plusSeconds(3 * HOUR), 2);
        sendWebhook(webhook(payOnline(first.get("manageCode").asText()), "evt-dp5"));
        UUID id = UUID.fromString(first.get("id").asText());
        mockMvc.perform(patch("/reservations/" + id + "/status").header("Authorization", "Bearer " + accessToken(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"NO_SHOW\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/reservations/" + id + "/deposit").header("Authorization", "Bearer " + accessToken(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deposit.status").value("RETAINED"))
                .andExpect(jsonPath("$.deposit.retained").value(50.00))
                .andExpect(jsonPath("$.deposit.outstanding").value(30.00))
                .andExpect(jsonPath("$.ledger.length()").value(3));

        // Staff can waive: the whole deposit goes back.
        JsonNode second = book("DP-6", Instant.now().plusSeconds(3 * HOUR), 2);
        sendWebhook(webhook(payOnline(second.get("manageCode").asText()), "evt-dp6"));
        UUID secondId = UUID.fromString(second.get("id").asText());
        mockMvc.perform(patch("/reservations/" + secondId + "/status").header("Authorization", "Bearer " + accessToken(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\",\"waiveFees\":true}"))
                .andExpect(status().isOk());
        ReservationEntity waived = reservationRepository.findById(secondId).orElseThrow();
        assertThat(waived.getDepositStatus()).isEqualTo(DepositStatus.REFUNDED);
        assertThat(total(waived, EntryType.FEE_RETAINED)).isZero();
    }

    @Test
    void cashDeposit_isTakenOffTheBillOnce_andTheLeftoverIsRefunded() throws Exception {
        policy(PaymentMode.OPTIONAL, "50.00", FeeType.NONE, "0", FeeType.NONE, "0");
        UserEntity cashier = createUser("Cashier", "+233240000303", "c@x.com", "secret123", Role.CASHIER);
        JsonNode created = book("DP-7", Instant.now().plusSeconds(48 * HOUR), 2);
        assertThat(created.get("status").asText()).isEqualTo("PENDING"); // optional: not held for payment
        UUID id = UUID.fromString(created.get("id").asText());

        mockMvc.perform(post("/reservations/" + id + "/deposit/pay").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CASH\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(reservationRepository.findById(id).orElseThrow().getDepositStatus()).isEqualTo(DepositStatus.PAID);

        UserEntity customer = createUser("Guest", "+233240000304", "g@x.com", "secret123", Role.CUSTOMER);
        UUID orderId = pickupOrder(customer, menuItem("Jollof", "20.00"));
        OrderEntity order = orderRepository.findById(orderId).orElseThrow();
        String reference = created.get("reference").asText();

        mockMvc.perform(post("/orders/" + orderId + "/reservation-deposit").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reservation\":\"" + reference + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(order.getTotal().doubleValue()))
                .andExpect(jsonPath("$.orderOutstanding").value(0));
        mockMvc.perform(post("/orders/" + orderId + "/reservation-deposit").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reservation\":\"" + reference + "\"}"))
                .andExpect(status().isConflict());

        // The bill is settled by a RESERVATION_DEPOSIT payment that cannot be refunded on its own.
        List<PaymentEntity> onOrder = paymentRepository.findByOrderIdAndStatus(orderId, PaymentStatus.SUCCESS);
        assertThat(onOrder).singleElement().satisfies(p -> assertThat(p.getMethod()).isEqualTo(PaymentMethod.RESERVATION_DEPOSIT));
        ReservationEntity stored = reservationRepository.findById(id).orElseThrow();
        assertThat(stored.getDepositStatus()).isEqualTo(DepositStatus.APPLIED);
        assertThat(total(stored, EntryType.DEPOSIT_REFUNDED)).isEqualByComparingTo(new BigDecimal("50.00").subtract(order.getTotal()));
    }

    @Test
    void settings_areValidated_andRestrictedToManagers() throws Exception {
        UserEntity admin = createUser("Admin", "+233240000305", "a@x.com", "secret123", Role.ADMIN);
        UserEntity cashier = createUser("Cash2", "+233240000306", "c2@x.com", "secret123", Role.CASHIER);
        String body = """
                {"paymentMode":"REQUIRED","depositType":"PER_GUEST","depositAmount":20,"minPartySize":4,"paymentHoldMins":30,
                 "depositDeductible":true,"freeCancelWindowMins":720,"refundWithinWindow":true,
                 "lateCancelFeeType":"PERCENT_OF_DEPOSIT","lateCancelFeeValue":%s,"noShowFeeType":"NONE","noShowFeeValue":0,
                 "shortfallPolicy":"WAIVE"}""";
        mockMvc.perform(put("/reservations/payment-settings").header("Authorization", "Bearer " + accessToken(cashier))
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("50")))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/reservations/payment-settings").header("Authorization", "Bearer " + accessToken(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("150")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/reservations/payment-settings").header("Authorization", "Bearer " + accessToken(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("50")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policy").isNotEmpty());

        // Per guest, only from 4 guests: 2 guests pay nothing, 5 pay 100.
        RestaurantTableEntity table = table("DP-8");
        mockMvc.perform(get("/reservations/deposit-policy").param("tableId", table.getId().toString()).param("partySize", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value(0));
        mockMvc.perform(get("/reservations/deposit-policy").param("tableId", table.getId().toString()).param("partySize", "5"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deposit").value(100.00));
    }

    // ----------------------------------------------------------------------------------------------- helpers

    private ReservationPaymentSettingsEntity policy(PaymentMode mode, String amount, FeeType late, String lateValue,
                                                    FeeType noShow, String noShowValue) {
        ReservationPaymentSettingsEntity s = new ReservationPaymentSettingsEntity();
        s.setPaymentMode(mode);
        s.setDepositAmount(new BigDecimal(amount));
        s.setLateCancelFeeType(late);
        s.setLateCancelFeeValue(new BigDecimal(lateValue));
        s.setNoShowFeeType(noShow);
        s.setNoShowFeeValue(new BigDecimal(noShowValue));
        return reservationPaymentSettingsRepository.save(s);
    }

    private JsonNode book(String tableNumber, Instant when, int partySize) throws Exception {
        return book(tableNumber, when.toString(), partySize, true);
    }

    private JsonNode book(String tableNumber, String when, int partySize, boolean newTable) throws Exception {
        RestaurantTableEntity table = newTable ? table(tableNumber)
                : restaurantTableRepository.findAll().stream().filter(t -> t.getNumber().equals(tableNumber)).findFirst().orElseThrow();
        String body = "{\"tableId\":\"" + table.getId() + "\",\"customerName\":\"Ama\",\"customerPhone\":\"0240000391\","
                + "\"partySize\":" + partySize + ",\"reservedAt\":\"" + when + "\"}";
        return objectMapper.readTree(mockMvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
    }

    private String payOnline(String code) throws Exception {
        String body = mockMvc.perform(post("/reservations/lookup/deposit/pay").header("X-Forwarded-For", "10.9.1.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"method\":\"MOBILE_MONEY\",\"momoPhone\":\"0240000391\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("paystackReference").asText();
    }

    private String webhook(String reference, String eventId) {
        return "{\"event\":\"charge.success\",\"data\":{\"id\":\"" + eventId + "\",\"reference\":\"" + reference + "\",\"status\":\"success\"}}";
    }

    private void sendWebhook(String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(paymentProps.getPaystack().getSecretKey().getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        String signature = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        mockMvc.perform(post("/payments/webhook").header("x-paystack-signature", signature)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
    }

    private List<?> ledger(ReservationEntity reservation, EntryType type) {
        return reservationLedgerRepository.findByReservationIdOrderByCreatedAtAsc(reservation.getId()).stream()
                .filter(e -> e.getEntryType() == type).toList();
    }

    private BigDecimal total(ReservationEntity reservation, EntryType type) {
        return reservationLedgerRepository.findByReservationIdOrderByCreatedAtAsc(reservation.getId()).stream()
                .filter(e -> e.getEntryType() == type)
                .map(e -> e.getAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private UUID pickupOrder(UserEntity customer, MenuItemEntity item) throws Exception {
        String body = mockMvc.perform(post("/orders").header("Authorization", "Bearer " + accessToken(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PICKUP\",\"pickupTime\":\"" + Instant.now().plusSeconds(1500)
                                + "\",\"items\":[{\"menuItemId\":\"" + item.getId() + "\",\"quantity\":1}]}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(body).get("id").asText());
    }

    private MenuItemEntity menuItem(String name, String price) {
        CategoryEntity category = new CategoryEntity();
        category.setName("Dep-" + name + "-" + System.nanoTime());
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

    private RestaurantTableEntity table(String number) {
        RestaurantTableEntity table = new RestaurantTableEntity();
        table.setNumber(number);
        table.setCapacity(6);
        table.setZone("Main");
        table.setStatus(TableStatus.AVAILABLE);
        table.setQrToken(number + "-token");
        return restaurantTableRepository.save(table);
    }
}
