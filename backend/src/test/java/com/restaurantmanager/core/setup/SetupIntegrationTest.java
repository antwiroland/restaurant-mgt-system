package com.restaurantmanager.core.setup;

import com.restaurantmanager.core.BaseIntegrationTest;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.profile.RestaurantProfileService;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SetupIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private SetupService setupService;
    @Autowired
    private BranchRepository branchRepository;
    @Autowired
    private RestaurantProfileService profileService;

    private String body(String phone, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "admin", Map.of("name", "Ama Owner", "phone", phone, "email", "ama@example.test", "password", password),
                "restaurant", Map.of("name", "Kenvo Osu", "address", "Oxford Street", "currency", "GHS"),
                "branch", Map.of("code", "osu", "name", "Osu")));
    }

    @Test
    void freshInstall_reportsInitialSetupRequired() throws Exception {
        mockMvc.perform(get("/setup/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setupRequired").value(true))
                .andExpect(jsonPath("$.mode").value("INITIAL"))
                .andExpect(jsonPath("$.tokenConfigured").value(false));
    }

    @Test
    void withoutOrWithWrongToken_isRefused() throws Exception {
        setupService.issueGeneratedToken();
        mockMvc.perform(post("/setup/admin").contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "Str0ngPassword")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", "not-the-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "Str0ngPassword")))
                .andExpect(status().isForbidden());
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void weakPassword_isRefused() throws Exception {
        String token = setupService.issueGeneratedToken();
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "short1")))
                .andExpect(status().isBadRequest());
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void validSetup_createsAdminBranchAndProfile_thenClosesSetup() throws Exception {
        String token = setupService.issueGeneratedToken();
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "Str0ngPassword")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mode").value("INITIAL"));

        UserEntity admin = userRepository.findByPhoneAnyFormat("+233200000001").orElseThrow();
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(passwordEncoder.matches("Str0ngPassword", admin.getPasswordHash())).isTrue();
        assertThat(branchRepository.findByCodeIgnoreCase("OSU")).isPresent();
        assertThat(profileService.get().name()).isEqualTo("Kenvo Osu");
        assertThat(auditLogRepository.findAll()).anyMatch(a -> a.getAction() == AuditAction.SYSTEM_SETUP_COMPLETED);
        assertThat(systemSetupRepository.findById(1).orElseThrow().getCompletedAt()).isNotNull();

        // The new admin can sign in
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"+233200000001\",\"password\":\"Str0ngPassword\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"));

        // Setup is closed: status says so, the token is spent, and a second attempt is refused.
        mockMvc.perform(get("/setup/status")).andExpect(jsonPath("$.setupRequired").value(false));
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000002", "Str0ngPassword")))
                .andExpect(status().isConflict());
        assertThat(userRepository.findAll()).filteredOn(u -> u.getRole() == Role.ADMIN).hasSize(1);
    }

    @Test
    void existingAdmin_meansNoSetup() throws Exception {
        createUser("Boss", "+233200000009", null, "Str0ngPassword", Role.ADMIN);
        String token = setupService.issueGeneratedToken();
        mockMvc.perform(get("/setup/status")).andExpect(jsonPath("$.setupRequired").value(false))
                .andExpect(jsonPath("$.mode").value("COMPLETE"));
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "Str0ngPassword")))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentSetupRequests_createExactlyOneAdmin() throws Exception {
        String token = setupService.issueGeneratedToken();
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String phone = "+23320000010" + i;
            Callable<Boolean> attempt = () -> {
                start.await();
                try {
                    setupService.complete(new SetupService.SetupRequest(
                            new SetupService.AdminDetails("Admin " + phone, phone, null, "Str0ngPassword"), null, null),
                            token, "127.0.0.1");
                    return true;
                } catch (ApiException ex) {
                    return false;
                } catch (RuntimeException ex) {
                    return false; // lock timeout / serialization failure from the database: also a refusal
                }
            };
            results.add(pool.submit(attempt));
        }
        start.countDown();
        int succeeded = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) succeeded++;
        }
        pool.shutdown();
        assertThat(succeeded).isEqualTo(1);
        assertThat(userRepository.findAll()).filteredOn(u -> u.getRole() == Role.ADMIN).hasSize(1);
    }

    @Test
    void afterSetup_lostAdmin_recoveryNeedsConfiguredToken() throws Exception {
        String token = setupService.issueGeneratedToken();
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000001", "Str0ngPassword")))
                .andExpect(status().isCreated());
        UserEntity admin = userRepository.findByPhoneAnyFormat("+233200000001").orElseThrow();
        admin.setActive(false);
        userRepository.save(admin);

        // No SETUP_TOKEN configured in this context: recovery stays closed, and a fresh generated token does not open it.
        mockMvc.perform(get("/setup/status"))
                .andExpect(jsonPath("$.setupRequired").value(false))
                .andExpect(jsonPath("$.mode").value("RECOVERY"));
        String regenerated = setupService.issueGeneratedToken();
        mockMvc.perform(post("/setup/admin").header("X-Setup-Token", regenerated)
                        .contentType(MediaType.APPLICATION_JSON).content(body("+233200000002", "Str0ngPassword")))
                .andExpect(status().isForbidden());
    }
}
