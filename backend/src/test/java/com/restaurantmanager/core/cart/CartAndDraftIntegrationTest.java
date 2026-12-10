package com.restaurantmanager.core.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 6: server-side customer carts and parked POS tickets. */
class CartAndDraftIntegrationTest extends BaseIntegrationTest {

    @Test
    void customerCart_roundTrips_andRefusesStaleWrites() throws Exception {
        UserEntity customer = createUser("Cart", "+233240000501", "cart@x.com", "secret123", Role.CUSTOMER);
        String token = "Bearer " + accessToken(customer);

        mockMvc.perform(get("/cart").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(0));

        mockMvc.perform(put("/cart").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"lines\":[{\"menuItemId\":\"x\",\"quantity\":2}],\"checkout\":{\"type\":\"PICKUP\"}},\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        // A second device still holding version 0 cannot overwrite.
        mockMvc.perform(put("/cart").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"lines\":[]},\"version\":0}"))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/cart").header("Authorization", token))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.payload.lines[0].quantity").value(2))
                .andExpect(jsonPath("$.payload.checkout.type").value("PICKUP"));

        mockMvc.perform(put("/cart").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":[1,2],\"version\":1}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/cart").header("Authorization", token)).andExpect(status().isNoContent());
        mockMvc.perform(get("/cart").header("Authorization", token)).andExpect(jsonPath("$.version").value(0));

        // Staff have no cart.
        UserEntity cashier = createUser("Till", "+233240000502", "till@x.com", "secret123", Role.CASHIER);
        mockMvc.perform(get("/cart").header("Authorization", "Bearer " + accessToken(cashier))).andExpect(status().isForbidden());
    }

    @Test
    void posDrafts_parkResumeUpdateAndDelete() throws Exception {
        UserEntity cashier = createUser("Till A", "+233240000503", "a@x.com", "secret123", Role.CASHIER);
        UserEntity other = createUser("Till B", "+233240000504", "b@x.com", "secret123", Role.CASHIER);
        String a = "Bearer " + accessToken(cashier);
        String b = "Bearer " + accessToken(other);

        String created = mockMvc.perform(post("/pos/drafts").header("Authorization", a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Table 4\",\"payload\":{\"lines\":[{\"menuItemId\":\"x\",\"quantity\":3},{\"menuItemId\":\"y\"}]}}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.itemCount").value(4))
                .andExpect(jsonPath("$.version").value(1))
                .andReturn().getResponse().getContentAsString();
        JsonNode draft = objectMapper.readTree(created);
        String id = draft.get("id").asText();

        // Another till in the same branch sees and resumes it.
        mockMvc.perform(get("/pos/drafts").header("Authorization", b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].label").value("Table 4"))
                .andExpect(jsonPath("$[0].createdByName").value("Till A"));
        mockMvc.perform(put("/pos/drafts/" + id).header("Authorization", b).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"lines\":[]},\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.itemCount").value(0));
        // The first till's stale copy is refused.
        mockMvc.perform(put("/pos/drafts/" + id).header("Authorization", a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"lines\":[]},\"version\":1}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/pos/drafts").header("Authorization", a).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\" \",\"payload\":{}}"))
                .andExpect(status().isBadRequest());

        // Drafts never become orders by themselves.
        assertThat(orderRepository.count()).isZero();

        mockMvc.perform(delete("/pos/drafts/" + id).header("Authorization", a)).andExpect(status().isNoContent());
        mockMvc.perform(get("/pos/drafts/" + id).header("Authorization", a)).andExpect(status().isNotFound());

        UserEntity customer = createUser("Cust", "+233240000505", "cu@x.com", "secret123", Role.CUSTOMER);
        mockMvc.perform(get("/pos/drafts").header("Authorization", "Bearer " + accessToken(customer))).andExpect(status().isForbidden());
    }
}
