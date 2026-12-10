package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.config.RateLimitProps;
import com.restaurantmanager.core.notification.sms.SmsGateway;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import com.restaurantmanager.core.user.UserEntity;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 1: reservation management codes. */
class ReservationCodeIntegrationTest extends BaseIntegrationTest {
    private static final Pattern CODE_IN_SMS = Pattern.compile("(RSV-[0-9A-Z]{5}-[0-9A-Z]{5})");
    private static final String PHONE = "+233240000091";

    @MockBean
    private SmsGateway smsGateway;
    @Autowired
    private RateLimitProps rateLimitProps;

    @BeforeEach
    void resetSms() {
        reset(smsGateway);
    }

    @Test
    void createGeneratesCodeReturnedOnceSentBySms_andStoredOnlyAsHash() throws Exception {
        JsonNode created = createGuestReservation("RC-1", Instant.now().plusSeconds(86_400));
        String code = created.get("manageCode").asText();
        assertThat(code).matches("RSV-[0-9A-Z]{5}-[0-9A-Z]{5}");
        assertThat(created.get("reference").asText()).matches("R-[0-9A-Z]{6}");
        assertThat(smsCode()).isEqualTo(code);

        ReservationEntity stored = reservationRepository.findAll().get(0);
        String bare = code.replace("RSV-", "").replace("-", "");
        assertThat(stored.getManageCodeHash()).hasSize(64).doesNotContain(bare);
        assertThat(stored.getManageCodeSealed()).doesNotContain(bare);

        // Staff lists never carry the code.
        UserEntity cashier = createUser("Cash", "+233240000092", "c@x.com", "secret123", Role.CASHIER);
        mockMvc.perform(get("/reservations").header("Authorization", "Bearer " + accessToken(cashier)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].manageCode").doesNotExist());
    }

    @Test
    void lookupIsCaseInsensitive_hidesIdsAndMasksPhone() throws Exception {
        String code = createGuestReservation("RC-2", Instant.now().plusSeconds(86_400)).get("manageCode").asText();
        String sloppy = code.toLowerCase().replace("-", " ");

        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.0.0.2")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(sloppy)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.partySize").value(2))
                .andExpect(jsonPath("$.tableNumber").value("RC-2"))
                .andExpect(jsonPath("$.customerPhoneMasked").value("•••• 0091"))
                .andExpect(jsonPath("$.cancellable").value(true))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.tableId").doesNotExist())
                .andExpect(jsonPath("$.customerPhone").doesNotExist());
    }

    @Test
    void unknownAndMalformedCodesGetTheSameNotFound() throws Exception {
        createGuestReservation("RC-3", Instant.now().plusSeconds(86_400));
        String unknown = mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.0.0.3")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody("RSV-00000-00000")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String malformed = mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.0.0.3")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody("hello")))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(unknown).get("message")).isEqualTo(objectMapper.readTree(malformed).get("message"));
    }

    @Test
    void cancelWithCode_cancelsOnce_auditsAndNotifies() throws Exception {
        String code = createGuestReservation("RC-4", Instant.now().plusSeconds(86_400)).get("manageCode").asText();
        clearInvocations(smsGateway);

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"reason\":\"Plans changed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellable").value(false));

        ReservationEntity stored = reservationRepository.findAll().get(0);
        assertThat(stored.getCancelReason()).isEqualTo("Plans changed");
        assertThat(stored.getCancelledVia()).isEqualTo("CUSTOMER_CODE");
        assertThat(auditLogRepository.findAll())
                .anyMatch(log -> log.getAction() == AuditAction.RESERVATION_CANCELLED && stored.getId().equals(log.getEntityId()));
        verify(smsGateway, atLeastOnce()).send(eq(PHONE), org.mockito.ArgumentMatchers.contains("cancelled"));

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.4")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(code)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This reservation is already cancelled"));
    }

    @Test
    void startedOrClosedReservationsCannotBeCancelled() throws Exception {
        String code = createGuestReservation("RC-5", Instant.now().plusSeconds(86_400)).get("manageCode").asText();
        ReservationEntity stored = reservationRepository.findAll().get(0);
        stored.setReservedAt(Instant.now().minusSeconds(600));
        reservationRepository.save(stored);
        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.5")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(code)))
                .andExpect(status().isConflict());

        stored.setReservedAt(Instant.now().plusSeconds(86_400));
        stored.setStatus(ReservationStatus.NO_SHOW);
        reservationRepository.save(stored);
        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.5")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(code)))
                .andExpect(status().isConflict());
        assertThat(reservationRepository.findById(stored.getId()).orElseThrow().getStatus()).isEqualTo(ReservationStatus.NO_SHOW);
    }

    @Test
    void signedInOwnerSeesTheirCode() throws Exception {
        UserEntity customer = createUser("Efua", PHONE, "efua@x.com", "secret123", Role.CUSTOMER);
        RestaurantTableEntity table = table("RC-6");
        String body = mockMvc.perform(post("/reservations").header("Authorization", "Bearer " + accessToken(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tableId\":\"" + table.getId() + "\",\"partySize\":3,\"reservedAt\":\""
                                + Instant.now().plusSeconds(90_000) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String code = objectMapper.readTree(body).get("manageCode").asText();

        mockMvc.perform(get("/reservations/mine").header("Authorization", "Bearer " + accessToken(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].manageCode").value(code));
    }

    @Test
    void staffReissue_invalidatesOldCode_andTextsTheNewOneToTheGuestOnly() throws Exception {
        JsonNode created = createGuestReservation("RC-7", Instant.now().plusSeconds(86_400));
        String oldCode = created.get("manageCode").asText();
        UUID id = UUID.fromString(created.get("id").asText());
        UserEntity manager = createUser("Mgr", "+233240000093", "m@x.com", "secret123", Role.MANAGER);
        clearInvocations(smsGateway);

        mockMvc.perform(post("/reservations/" + id + "/code/reissue").header("Authorization", "Bearer " + accessToken(manager)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.manageCode").doesNotExist());
        String newCode = smsCode();
        assertThat(newCode).isNotEqualTo(oldCode);

        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.0.0.7")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(oldCode)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.0.0.7")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(newCode)))
                .andExpect(status().isOk());
        assertThat(auditLogRepository.findAll()).anyMatch(log -> log.getAction() == AuditAction.RESERVATION_CODE_REISSUED);
    }

    @Test
    void staffCannotReopenACancelledReservation() throws Exception {
        String code = createGuestReservation("RC-8", Instant.now().plusSeconds(86_400)).get("manageCode").asText();
        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.8")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(code)))
                .andExpect(status().isOk());
        UserEntity manager = createUser("Mgr", "+233240000094", "m2@x.com", "secret123", Role.MANAGER);
        UUID id = reservationRepository.findAll().get(0).getId();
        mockMvc.perform(patch("/reservations/" + id + "/status").header("Authorization", "Bearer " + accessToken(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void cancelledSlotCanBeBookedAgain() throws Exception {
        Instant when = Instant.now().plusSeconds(86_400);
        String code = createGuestReservation("RC-9", when).get("manageCode").asText();
        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.0.0.9")
                        .contentType(MediaType.APPLICATION_JSON).content(codeBody(code)))
                .andExpect(status().isOk());
        RestaurantTableEntity table = restaurantTableRepository.findAll().get(0);
        mockMvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content(guestBody(table, when)))
                .andExpect(status().isCreated());
    }

    @Test
    void lookupIsRateLimitedPerClient() throws Exception {
        int previous = rateLimitProps.getCodeLookupRequests();
        boolean wasEnabled = rateLimitProps.isEnabled();
        rateLimitProps.setEnabled(true); // off by default in tests
        rateLimitProps.setCodeLookupRequests(3);
        try {
            for (int i = 0; i < 3; i++) {
                mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.9.9.9")
                                .contentType(MediaType.APPLICATION_JSON).content(codeBody("RSV-00000-0000" + i)))
                        .andExpect(status().isNotFound());
            }
            mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.9.9.9")
                            .contentType(MediaType.APPLICATION_JSON).content(codeBody("RSV-00000-00009")))
                    .andExpect(status().isTooManyRequests());
        } finally {
            rateLimitProps.setCodeLookupRequests(previous);
            rateLimitProps.setEnabled(wasEnabled);
        }
    }

    private JsonNode createGuestReservation(String tableNumber, Instant when) throws Exception {
        RestaurantTableEntity table = table(tableNumber);
        String body = mockMvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON).content(guestBody(table, when)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private String guestBody(RestaurantTableEntity table, Instant when) {
        return "{\"tableId\":\"" + table.getId() + "\",\"customerName\":\"Ama\",\"customerPhone\":\"0240000091\","
                + "\"partySize\":2,\"reservedAt\":\"" + when + "\"}";
    }

    private String codeBody(String code) {
        return "{\"code\":\"" + code + "\"}";
    }

    private String smsCode() {
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(smsGateway, atLeastOnce()).send(eq(PHONE), message.capture());
        String last = message.getAllValues().get(message.getAllValues().size() - 1);
        Matcher matcher = CODE_IN_SMS.matcher(last);
        assertThat(matcher.find()).as("SMS should carry the code: %s", last).isTrue();
        return matcher.group(1);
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
