package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.SecureCodes;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.table.TableStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Codes issued before a rotation of the codes secret keep working, and are re-stored under the new secret. */
@TestPropertySource(properties = {"app.codes.secret=new-codes-secret", "app.codes.previous-secrets=old-codes-secret"})
class CodeSecretRotationIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private SecureCodes secureCodes;

    @Test
    void reservationCodeFromBeforeTheRotationStillFindsAndCancelsTheBooking() throws Exception {
        RestaurantTableEntity table = new RestaurantTableEntity();
        table.setNumber("ROT-1");
        table.setCapacity(4);
        table.setZone("Main");
        table.setStatus(TableStatus.AVAILABLE);
        table.setQrToken("rot-1-token");
        table = restaurantTableRepository.save(table);
        String body = mockMvc.perform(post("/reservations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tableId\":\"" + table.getId() + "\",\"customerName\":\"Ama\",\"customerPhone\":\"0240000191\","
                                + "\"partySize\":2,\"reservedAt\":\"" + Instant.now().plusSeconds(86_400) + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(objectMapper.readTree(body).get("id").asText());

        // Pretend the booking was made before the rotation: its code is stored under the old secret.
        String code = "RSV-ABCDE-23456";
        SecureCodes old = new SecureCodes("old-codes-secret");
        ReservationEntity reservation = reservationRepository.findById(id).orElseThrow();
        reservation.setManageCodeHash(old.hash("ABCDE23456"));
        reservation.setManageCodeSealed(old.encrypt("ABCDE23456"));
        reservationRepository.save(reservation);

        mockMvc.perform(post("/reservations/lookup").header("X-Forwarded-For", "10.9.0.1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tableNumber").value("ROT-1"));

        mockMvc.perform(post("/reservations/lookup/cancel").header("X-Forwarded-For", "10.9.0.1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\",\"reason\":\"test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        ReservationEntity rekeyed = reservationRepository.findById(id).orElseThrow();
        assertThat(rekeyed.getManageCodeHash()).isEqualTo(secureCodes.hash("ABCDE23456"));
        assertThat(secureCodes.decrypt(rekeyed.getManageCodeSealed())).contains("ABCDE23456");
        assertThat(new SecureCodes("new-codes-secret").decrypt(rekeyed.getManageCodeSealed())).contains("ABCDE23456");
    }
}
