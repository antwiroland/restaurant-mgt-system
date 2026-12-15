package com.restaurantmanager.core.settings;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.hr.HrIntegrationTestSupport;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.user.UserEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Admin settings: who can see and change each section, validation, secrets (encrypted, never returned), branch
 * overrides, version conflicts, audit, the one-time import of the old configuration, and that a saved setting
 * changes behaviour at once.
 */
class AdminSettingsIntegrationTest extends HrIntegrationTestSupport {
    private static final String SECRET = "sk_test_settingsSecret12345";

    @Autowired private SettingsService settingsService;
    @Autowired private PaymentSettingsRepository paymentSettings;
    @Autowired private OrderSettingsRepository orderSettings;
    @Autowired private MailSettingsRepository mailSettings;
    @Autowired private SettingsPermissionRepository permissions;
    @Autowired private EmailTemplateRepository templates;
    @Autowired private JdbcTemplate jdbc;

    private BranchEntity accra;
    private BranchEntity kumasi;
    private UserEntity admin;
    private UserEntity manager;
    private UserEntity cashier;
    private UserEntity customer;
    private MenuItemEntity dish;

    @BeforeEach
    void setUp() {
        accra = branch("ACC");
        kumasi = branch("KSI");
        admin = staff("Admin", Role.ADMIN, accra);
        manager = staff("Manager", Role.MANAGER, accra);
        cashier = staff("Cashier", Role.CASHIER, accra);
        customer = createUser("Customer", "+233249900001", "settings.customer@x.com", "secret123", Role.CUSTOMER);
        dish = createMenuItem("Settings dish", "40.00");
    }

    /** Settings rows survive the per-test cleanup: put back what the other tests rely on. */
    @AfterEach
    void restoreSettings() {
        PaymentSettingsEntity p = paymentSettings.findById(1).orElseThrow();
        p.setGateway("SIMULATED");
        p.setPaystackEnvironment("TEST");
        p.setPaystackPublicKey(null);
        p.setPaystackSecretKey("test_paystack_secret");
        p.setCashEnabled(true);
        p.setMobileMoneyEnabled(true);
        p.setCardEnabled(true);
        p.setRequireOpenShiftForCash(false);
        paymentSettings.save(p);
        orderSettings.findByBranchIdIsNotNull().forEach(orderSettings::delete);
        OrderSettingsEntity o = orderSettings.findFirstByBranchIdIsNull().orElseThrow();
        o.setAcceptingOnlineOrders(true);
        o.setPausedMessage(null);
        o.setPickupEnabled(true);
        o.setDeliveryEnabled(true);
        o.setMinimumOrderAmount(BigDecimal.ZERO);
        o.setCustomerCanCancelPending(true);
        orderSettings.save(o);
        mailSettings.findById(1).ifPresent(m -> {
            m.setEnabled(false);
            m.setPassword(null);
            mailSettings.save(m);
        });
        permissions.deleteAll();
        templates.deleteAll();
        settingsService.evict();
    }

    // ------------------------------------------------------------------ access

    @Test
    void eachRoleSeesOnlyItsSections() throws Exception {
        JsonNode overview = json(getJson("/settings", admin).andExpect(status().isOk()));
        assertThat(overview.get("canManageAccess").asBoolean()).isTrue();
        overview.get("sections").forEach(s -> assertThat(s.get("canManage").asBoolean()).isTrue());

        // Managers: the restaurant profile, and read-only operations; nothing sensitive.
        getJson("/settings/orders", manager).andExpect(status().isOk());
        putJson("/settings/orders", Map.of("acceptingOnlineOrders", false), manager).andExpect(status().isForbidden());
        getJson("/settings/payments", manager).andExpect(status().isForbidden());
        getJson("/settings/mail", manager).andExpect(status().isForbidden());
        getJson("/settings/payroll", manager).andExpect(status().isForbidden());
        getJson("/settings/access", manager).andExpect(status().isForbidden());

        getJson("/settings/orders", cashier).andExpect(status().isForbidden());
        getJson("/settings/payments", customer).andExpect(status().isForbidden());
    }

    @Test
    void anAdminCanGrantOneSectionToAStaffMember() throws Exception {
        getJson("/settings/payroll", cashier).andExpect(status().isForbidden());
        putJson("/settings/access/users/" + cashier.getId(), Map.of("permissions", List.of("settings.payroll.view")), manager)
                .andExpect(status().isForbidden());
        putJson("/settings/access/users/" + cashier.getId(), Map.of("permissions", List.of("settings.payroll.view")), admin)
                .andExpect(status().isOk());

        getJson("/settings/payroll", cashier).andExpect(status().isOk());
        putJson("/settings/payroll", Map.of("disbursementProvider", "NONE", "payoutCheckAfterMinutes", 5, "notifyPayslips", true), cashier)
                .andExpect(status().isForbidden());
        getJson("/settings/payments", cashier).andExpect(status().isForbidden());
        assertThat(auditLogRepository.findByAction(AuditAction.SETTINGS_ACCESS_CHANGED)).isNotEmpty();
    }

    // ------------------------------------------------------------------ secrets and payments

    @Test
    void paystackSecretIsEncryptedNeverReturnedAndUsedAtOnce() throws Exception {
        String body = json(putJson("/settings/payments", payments("PAYSTACK", "TEST", SECRET), admin).andExpect(status().isOk())).toString();
        assertThat(body).doesNotContain(SECRET);

        String response = getJson("/settings/payments", admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.paystackSecretKeySet").value(true))
                .andExpect(jsonPath("$.gateway").value("PAYSTACK"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain(SECRET);

        String stored = jdbc.queryForObject("select paystack_secret_key from settings_payments where id = 1", String.class);
        assertThat(stored).startsWith("enc:").doesNotContain(SECRET);
        assertThat(settingsService.payments().paystackSecretKey()).isEqualTo(SECRET);

        // The audit says the key changed, never what it is.
        String audit = auditLogRepository.findByAction(AuditAction.SETTINGS_CHANGED).stream()
                .map(a -> a.getMetadata()).reduce("", String::concat);
        assertThat(audit).contains("paystackSecretKey").doesNotContain(SECRET);

        // Webhooks are now checked with the new key: one signed with the old key is refused.
        String payload = "{\"event\":\"charge.success\",\"data\":{\"reference\":\"nope\"}}";
        mockMvc.perform(post("/payments/webhook").header("x-paystack-signature", sign("test_paystack_secret", payload))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());

        // Saving without a key keeps the stored one.
        putJson("/settings/payments", payments("PAYSTACK", "TEST", null), admin).andExpect(status().isOk());
        assertThat(settingsService.payments().paystackSecretKey()).isEqualTo(SECRET);
    }

    @Test
    void paymentSettingsAreValidated() throws Exception {
        putJson("/settings/payments", payments("PAYSTACK", "TEST", "sk_live_wrongEnvironment123"), admin).andExpect(status().isBadRequest());
        putJson("/settings/payments", payments("PAYSTACK", "TEST", "not-a-key"), admin).andExpect(status().isBadRequest());
        Map<String, Object> noMethods = payments("SIMULATED", "TEST", null);
        noMethods.put("cashEnabled", false);
        noMethods.put("mobileMoneyEnabled", false);
        noMethods.put("cardEnabled", false);
        putJson("/settings/payments", noMethods, admin).andExpect(status().isBadRequest());
        Map<String, Object> badChannel = payments("SIMULATED", "TEST", null);
        badChannel.put("onlineChannels", List.of("crypto"));
        putJson("/settings/payments", badChannel, admin).andExpect(status().isBadRequest());
    }

    @Test
    void aSwitchedOffPaymentMethodIsRefused() throws Exception {
        Map<String, Object> body = payments("SIMULATED", "TEST", null);
        body.put("cashEnabled", false);
        putJson("/settings/payments", body, admin).andExpect(status().isOk());
        String order = customerOrder(null).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String orderId = objectMapper.readTree(order).get("id").asText();
        postJson("/payments/initiate", Map.of("orderId", orderId, "method", "CASH", "idempotencyKey", "settings-cash-1",
                "amountTendered", 50), cashier)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Cash payments are switched off"));
    }

    @Test
    void staleVersionIsAConflict() throws Exception {
        JsonNode current = json(getJson("/settings/payments", admin));
        long version = current.get("meta").get("version").asLong();
        Map<String, Object> body = payments("SIMULATED", "TEST", null);
        body.put("version", version);
        putJson("/settings/payments", body, admin).andExpect(status().isOk());
        putJson("/settings/payments", body, admin).andExpect(status().isConflict());
    }

    @Test
    void mailPasswordIsWriteOnly() throws Exception {
        Map<String, Object> mail = new HashMap<>(Map.of("enabled", true, "host", "smtp.example.test", "port", 587,
                "username", "mailer", "password", "Sup3r-secret-pass", "auth", true, "security", "STARTTLS",
                "fromAddress", "orders@example.test"));
        String body = putJson("/settings/mail", mail, admin).andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordSet").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Sup3r-secret-pass");
        assertThat(jdbc.queryForObject("select password from settings_mail where id = 1", String.class)).startsWith("enc:");

        mail.remove("username");
        putJson("/settings/mail", mail, admin).andExpect(status().isBadRequest()); // auth on needs a username
    }

    // ------------------------------------------------------------------ orders: branch overrides take effect

    @Test
    void branchOverrideWinsAndRemovingItRestoresTheOrganisationValue() throws Exception {
        putJson("/settings/orders", Map.of("branchId", kumasi.getId(), "acceptingOnlineOrders", false,
                "pausedMessage", "Kumasi kitchen closed for maintenance"), admin).andExpect(status().isOk());

        assertThat(settingsService.orders(kumasi.getId()).acceptingOnlineOrders()).isFalse();
        assertThat(settingsService.orders(accra.getId()).acceptingOnlineOrders()).isTrue();
        customerOrder(kumasi).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Kumasi kitchen closed for maintenance"));
        customerOrder(accra).andExpect(status().isCreated());
        // Staff at the POS are not bound by the online rules.
        postJson("/orders", Map.of("type", "PICKUP", "branchId", kumasi.getId(),
                "items", List.of(Map.of("menuItemId", dish.getId(), "quantity", 1))), cashier).andExpect(status().isCreated());

        mockMvc.perform(delete("/settings/orders/branches/" + kumasi.getId()).header("Authorization", bearer(admin)))
                .andExpect(status().is2xxSuccessful());
        customerOrder(kumasi).andExpect(status().isCreated());
    }

    @Test
    void organisationOrderRulesApplyToCustomers() throws Exception {
        JsonNode current = json(getJson("/settings/orders", admin));
        Map<String, Object> values = objectMapper.convertValue(current.get("values"), Map.class);
        values.put("minimumOrderAmount", 100);
        values.put("customerCanCancelPending", false);
        values.remove("branchId");
        putJson("/settings/orders", values, admin).andExpect(status().isOk());

        customerOrder(accra).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The minimum order is GHS 100.00"));

        values.put("minimumOrderAmount", 0);
        putJson("/settings/orders", values, admin).andExpect(status().isOk());
        String orderId = json(customerOrder(accra).andExpect(status().isCreated())).get("id").asText();
        mockMvc.perform(delete("/orders/" + orderId).header("Authorization", bearer(customer))).andExpect(status().isForbidden());

        // Branch rows may not set organisation-only values.
        putJson("/settings/orders", Map.of("branchId", accra.getId(), "feedbackWindowDays", 3), admin).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ import and templates

    @Test
    void theOldConfigurationWasImportedOnFirstStart() {
        // From the test application.yml / BaseIntegrationTest properties (the old keys).
        assertThat(settingsService.payments().paystackSecretKey()).isEqualTo("test_paystack_secret");
        assertThat(settingsService.payments().gateway()).isEqualTo("SIMULATED");
        assertThat(settingsService.payments().requireOpenShiftForCash()).isFalse();
        assertThat(orderSettings.findFirstByBranchIdIsNull()).isPresent();
    }

    @Test
    void emailTemplatesRejectUnknownPlaceholdersAndPreview() throws Exception {
        putJson("/settings/email/templates/ORDER_CONFIRMATION", Map.of("enabled", true, "subject", "Order {{orderNumber}}",
                "body", "Hi {{customerName}}, your {{password}}"), admin).andExpect(status().isBadRequest());
        putJson("/settings/email/templates/ORDER_CONFIRMATION", Map.of("enabled", true, "subject", "Order {{orderNumber}}",
                "body", "Hi {{customerName}}, total {{total}}."), admin).andExpect(status().isOk());

        JsonNode preview = json(postJson("/settings/email/templates/ORDER_CONFIRMATION/preview",
                Map.of("enabled", true, "subject", "Order {{orderNumber}}", "body", "Hi {{customerName}}, total {{total}}."), admin)
                .andExpect(status().isOk()));
        assertThat(preview.get("body").asText()).doesNotContain("{{");

        putJson("/settings/email/templates/ORDER_CONFIRMATION", Map.of("enabled", true, "subject", "x", "body", "y"), manager)
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ helpers

    private MenuItemEntity createMenuItem(String name, String price) {
        com.restaurantmanager.core.menu.CategoryEntity category = new com.restaurantmanager.core.menu.CategoryEntity();
        category.setName("Settings-" + name + "-" + System.nanoTime());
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

    private Map<String, Object> payments(String gateway, String environment, String secret) {
        Map<String, Object> body = new HashMap<>();
        body.put("gateway", gateway);
        body.put("paystackEnvironment", environment);
        body.put("paystackPublicKey", secret == null ? null : "pk_test_settingsPublic");
        body.put("paystackSecretKey", secret);
        body.put("cashEnabled", true);
        body.put("mobileMoneyEnabled", true);
        body.put("cardEnabled", true);
        body.put("onlineChannels", List.of("mobile_money", "card"));
        body.put("requireOpenShiftForCash", false);
        body.put("pendingCheckAfterMinutes", 15);
        return body;
    }

    private ResultActions customerOrder(BranchEntity branch) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("type", "PICKUP");
        body.put("items", List.of(Map.of("menuItemId", dish.getId(), "quantity", 1)));
        if (branch != null) body.put("branchId", branch.getId());
        return postJson("/orders", body, customer);
    }

    private static String sign(String secret, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
