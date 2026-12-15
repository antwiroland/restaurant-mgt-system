package com.restaurantmanager.core.setup;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** With SETUP_TOKEN configured, an installation that lost every administrator can be recovered. */
@TestPropertySource(properties = "app.setup.token=operator-configured-token-123")
class SetupRecoveryIntegrationTest extends BaseIntegrationTest {

    @Test
    void lostAdmin_recoveredWithConfiguredToken() throws Exception {
        UserEntity old = createUser("Old Admin", "+233200000001", null, "Str0ngPassword", Role.ADMIN);
        old.setActive(false);
        userRepository.save(old);
        SystemSetupEntity setup = new SystemSetupEntity();
        setup.setCompletedAt(Instant.now().minusSeconds(86_400));
        systemSetupRepository.save(setup);

        mockMvc.perform(get("/setup/status"))
                .andExpect(jsonPath("$.setupRequired").value(true))
                .andExpect(jsonPath("$.mode").value("RECOVERY"))
                .andExpect(jsonPath("$.tokenConfigured").value(true));

        String body = objectMapper.writeValueAsString(Map.of(
                "admin", Map.of("name", "New Admin", "phone", "+233200000002", "password", "An0therStrongOne")));
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", "wrong").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", "operator-configured-token-123")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("RECOVERY"));

        SystemSetupEntity after = systemSetupRepository.findById(1).orElseThrow();
        assertThat(after.getRecoveryCount()).isEqualTo(1);
        assertThat(userRepository.findByPhoneAnyFormat("+233200000002").orElseThrow().getRole()).isEqualTo(Role.ADMIN);
    }
}
