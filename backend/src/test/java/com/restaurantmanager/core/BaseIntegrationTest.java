package com.restaurantmanager.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.audit.AuditLogRepository;
import com.restaurantmanager.core.auth.RefreshTokenRepository;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.menu.CategoryRepository;
import com.restaurantmanager.core.menu.MenuModifierGroupRepository;
import com.restaurantmanager.core.menu.MenuModifierOptionRepository;
import com.restaurantmanager.core.menu.MenuItemRepository;
import com.restaurantmanager.core.order.GroupOrderSessionRepository;
import com.restaurantmanager.core.order.GroupSessionItemRepository;
import com.restaurantmanager.core.order.GroupSessionParticipantRepository;
import com.restaurantmanager.core.order.OrderItemRepository;
import com.restaurantmanager.core.order.OrderRepository;
import com.restaurantmanager.core.payment.PaymentRepository;
import com.restaurantmanager.core.payment.PaymentWebhookEventRepository;
import com.restaurantmanager.core.promotion.PromoCodeRepository;
import com.restaurantmanager.core.security.SecurityGuardService;
import com.restaurantmanager.core.reservation.ReservationRepository;
import com.restaurantmanager.core.security.JwtService;
import com.restaurantmanager.core.table.RestaurantTableRepository;
import com.restaurantmanager.core.table.access.TableGuestAccessRepository;
import com.restaurantmanager.core.table.access.TableGuestAccessService;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class BaseIntegrationTest {
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:testdb;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.username", () -> "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("security.jwt.secret", () -> "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        registry.add("security.jwt.access-ttl-seconds", () -> "900");
        registry.add("security.jwt.refresh-ttl-seconds", () -> "1209600");
        registry.add("security.jwt.override-ttl-seconds", () -> "5");
        registry.add("payments.paystack.secret-key", () -> "test_paystack_secret");
        registry.add("payments.reconciliation.enabled", () -> "false");
        registry.add("auth.otp.required-for-registration", () -> "false");
    }

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected TableGuestAccessRepository tableGuestAccessRepository;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected UserRepository userRepository;
    @Autowired
    protected PasswordEncoder passwordEncoder;
    @Autowired
    protected JwtService jwtService;
    @Autowired
    protected RefreshTokenRepository refreshTokenRepository;
    @Autowired
    protected AuditLogRepository auditLogRepository;
    @Autowired
    protected ReservationRepository reservationRepository;
    @Autowired
    protected RestaurantTableRepository restaurantTableRepository;
    @Autowired
    protected MenuItemRepository menuItemRepository;
    @Autowired
    protected CategoryRepository categoryRepository;
    @Autowired
    protected MenuModifierGroupRepository menuModifierGroupRepository;
    @Autowired
    protected MenuModifierOptionRepository menuModifierOptionRepository;
    @Autowired
    protected OrderRepository orderRepository;
    @Autowired
    protected OrderItemRepository orderItemRepository;
    @Autowired
    protected com.restaurantmanager.core.shift.CashierShiftRepository cashierShiftRepository;
    @Autowired
    protected com.restaurantmanager.core.shift.CashMovementRepository cashMovementRepository;
    @Autowired
    protected com.restaurantmanager.core.order.OrderItemModifierRepository orderItemModifierRepository;
    @Autowired
    protected GroupOrderSessionRepository groupOrderSessionRepository;
    @Autowired
    protected GroupSessionParticipantRepository groupSessionParticipantRepository;
    @Autowired
    protected GroupSessionItemRepository groupSessionItemRepository;
    @Autowired
    protected PaymentRepository paymentRepository;
    @Autowired
    protected PaymentWebhookEventRepository paymentWebhookEventRepository;
    @Autowired
    protected PromoCodeRepository promoCodeRepository;
    @Autowired
    protected com.restaurantmanager.core.promotion.PromoRedemptionRepository promoRedemptionRepository;
    @Autowired
    protected com.restaurantmanager.core.cart.CustomerCartRepository customerCartRepository;
    @Autowired
    protected com.restaurantmanager.core.order.draft.PosDraftRepository posDraftRepository;

    @org.springframework.beans.factory.annotation.Autowired
    protected com.restaurantmanager.core.order.edit.OrderModificationRepository orderModificationRepository;
    @Autowired
    protected com.restaurantmanager.core.reservation.deposit.ReservationLedgerRepository reservationLedgerRepository;
    @Autowired
    protected com.restaurantmanager.core.reservation.deposit.DepositApplicationRepository depositApplicationRepository;
    @Autowired
    protected com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsRepository reservationPaymentSettingsRepository;
    @Autowired
    protected com.restaurantmanager.core.payment.PaymentRefundRepository paymentRefundRepository;
    @Autowired
    protected com.restaurantmanager.core.promotion.MenuOfferRepository menuOfferRepository;
    @Autowired
    protected com.restaurantmanager.core.auth.account.AccountTokenRepository accountTokenRepository;
    @Autowired
    protected com.restaurantmanager.core.workforce.TimeEntryRepository timeEntryRepository;
    @Autowired
    protected com.restaurantmanager.core.workforce.WorkScheduleRepository workScheduleRepository;
    @Autowired
    protected com.restaurantmanager.core.feedback.OrderFeedbackRepository orderFeedbackRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.StockMovementRepository stockMovementRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.RecipeLineRepository recipeLineRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.IngredientStockRepository ingredientStockRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.ModifierRecipeLineRepository modifierRecipeLineRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.MenuItemStockoutRepository menuItemStockoutRepository;
    @Autowired
    protected com.restaurantmanager.core.inventory.IngredientRepository ingredientRepositoryForCleanup;
    @Autowired
    protected com.restaurantmanager.core.payment.split.PaymentSplitRepository paymentSplitRepository;
    @Autowired
    protected com.restaurantmanager.core.billing.TaxRateRepository taxRateRepositoryForCleanup;
    @Autowired
    protected com.restaurantmanager.core.billing.BillingSettingsRepository billingSettingsRepositoryForCleanup;
    @Autowired
    protected com.restaurantmanager.core.billing.OrderTaxLineRepository orderTaxLineRepository;
    @Autowired
    protected com.restaurantmanager.core.delivery.DeliveryZoneRepository deliveryZoneRepository;
    @Autowired
    protected com.restaurantmanager.core.auth.otp.OtpChallengeRepository otpChallengeRepository;
    @Autowired
    protected com.restaurantmanager.core.table.qr.TableMobileSessionRepository tableMobileSessionRepository;
    @Autowired
    protected com.restaurantmanager.core.financial.ReconciliationSignOffRepository reconciliationSignOffRepository;
    @Autowired
    protected com.restaurantmanager.core.loyalty.LoyaltyBalanceRepository loyaltyBalanceRepository;
    @Autowired
    protected com.restaurantmanager.core.loyalty.LoyaltyTransactionRepository loyaltyTransactionRepository;
    @Autowired
    protected SecurityGuardService securityGuardService;

    @Autowired
    protected com.restaurantmanager.core.servicerequest.ServiceRequestRepository serviceRequestRepository;
    @Autowired
    protected com.restaurantmanager.core.printing.PrinterRepository printerRepository;
    @Autowired
    protected com.restaurantmanager.core.notification.push.PushDeviceRepository pushDeviceRepository;
    @Autowired
    protected com.restaurantmanager.core.notification.center.UserNotificationRepository userNotificationRepository;
    @Autowired
    protected com.restaurantmanager.core.favourite.FavouriteRepository favouriteRepository;

    @Autowired
    protected com.restaurantmanager.core.hr.HrTestCleanup hrTestCleanup;
    @Autowired
    protected com.restaurantmanager.core.store.StoreTestCleanup storeTestCleanup;
    @Autowired
    protected com.restaurantmanager.core.table.payment.WalkoutRepository walkoutRepository;

    @Autowired
    protected com.restaurantmanager.core.dining.CourseStatusHistoryRepository courseStatusHistoryRepository;
    @Autowired
    protected com.restaurantmanager.core.dining.CourseReleaseRequestRepository courseReleaseRequestRepository;
    @Autowired
    protected com.restaurantmanager.core.dining.DiningOrderCourseRepository diningOrderCourseRepository;
    @Autowired
    protected com.restaurantmanager.core.dining.DiningOrderRepository diningOrderRepository;
    @Autowired
    protected com.restaurantmanager.core.dining.DiningCourseRepository diningCourseRepository;
    @Autowired
    protected com.restaurantmanager.core.setup.SystemSetupRepository systemSetupRepository;

    @BeforeEach
    void cleanupDb() {
        systemSetupRepository.deleteAll();
        storeTestCleanup.clean();
        hrTestCleanup.clean();
        serviceRequestRepository.deleteAll();
        tableGuestAccessRepository.deleteAll();
        printerRepository.deleteAll();
        pushDeviceRepository.deleteAll();
        userNotificationRepository.deleteAll();
        favouriteRepository.deleteAll();
        customerCartRepository.deleteAll();
        posDraftRepository.deleteAll();
        orderModificationRepository.deleteAll();
        reservationLedgerRepository.deleteAll();
        depositApplicationRepository.deleteAll();
        reservationPaymentSettingsRepository.deleteAll();
        promoRedemptionRepository.deleteAll();
        promoCodeRepository.deleteAll();
        paymentRefundRepository.deleteAll();
        menuOfferRepository.deleteAll();
        accountTokenRepository.deleteAll();
        timeEntryRepository.deleteAll();
        workScheduleRepository.deleteAll();
        orderFeedbackRepository.deleteAll();
        stockMovementRepository.deleteAll();
        recipeLineRepository.deleteAll();
        modifierRecipeLineRepository.deleteAll();
        ingredientStockRepository.deleteAll();
        menuItemStockoutRepository.deleteAll();
        ingredientRepositoryForCleanup.deleteAll();
        orderTaxLineRepository.deleteAll();
        taxRateRepositoryForCleanup.deleteAll();
        billingSettingsRepositoryForCleanup.deleteAll();
        otpChallengeRepository.deleteAll();
        tableMobileSessionRepository.deleteAll();
        reconciliationSignOffRepository.deleteAll();
        loyaltyTransactionRepository.deleteAll();
        loyaltyBalanceRepository.deleteAll();
        paymentWebhookEventRepository.deleteAll();
        paymentRepository.deleteAll();
        paymentSplitRepository.deleteAll();
        orderItemModifierRepository.deleteAll();
        orderItemRepository.deleteAll();
        orderRepository.deleteAll();
        courseStatusHistoryRepository.deleteAll();
        courseReleaseRequestRepository.deleteAll();
        diningOrderCourseRepository.deleteAll();
        diningOrderRepository.deleteAll();
        diningCourseRepository.deleteAll();
        walkoutRepository.deleteAll();
        deliveryZoneRepository.deleteAll();
        groupSessionItemRepository.deleteAll();
        groupSessionParticipantRepository.deleteAll();
        groupOrderSessionRepository.deleteAll();
        reservationRepository.deleteAll();
        restaurantTableRepository.deleteAll();
        menuModifierOptionRepository.deleteAll();
        menuModifierGroupRepository.deleteAll();
        menuItemRepository.deleteAll();
        categoryRepository.deleteAll();
        auditLogRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        cashMovementRepository.deleteAll();
        cashierShiftRepository.deleteAll();
        userRepository.deleteAll();
        securityGuardService.clearAllLoginFailures();
    }

    protected UserEntity createUser(String name, String phone, String email, String rawPassword, Role role) {
        UserEntity user = new UserEntity();
        user.setName(name);
        user.setPhone(phone);
        user.setEmail(email);
        user.setRole(role);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        return userRepository.save(user);
    }

    /** Default phone number guests use for a table's QR pages in tests. */
    protected static final String TABLE_GUEST_PHONE = "0244000111";

    /** Enters a phone number for the table behind a QR token and returns the access token the guest pages need. */
    protected String tableAccess(String qrToken, String phone) throws Exception {
        String body = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/tables/public/" + qrToken + "/access").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + phone + "\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(body).get("accessToken").asText();
        lastTableAccess.put(qrToken, token);
        return token;
    }

    /** The access token from the latest {@link #tableAccess} call per table QR token. */
    private final java.util.Map<String, String> lastTableAccess = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Sends the latest access token verified for the table the request is about: the QR token in the path
     * ({@code /tables/{token}/...}) or, for placing an order, the {@code tableToken} in the JSON body.
     */
    protected RequestPostProcessor tableGuest() {
        return request -> {
            String qrToken = null;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("/tables/(?:public/)?([^/]+)").matcher(request.getRequestURI());
            if (m.find()) {
                qrToken = m.group(1);
            } else {
                try {
                    var tableToken = objectMapper.readTree(request.getContentAsByteArray()).get("tableToken");
                    qrToken = tableToken == null ? null : tableToken.asText();
                } catch (java.io.IOException ignored) {
                    // not JSON
                }
            }
            String token = qrToken == null ? null : lastTableAccess.get(qrToken);
            if (token != null) {
                request.addHeader(TableGuestAccessService.HEADER, token);
            }
            return request;
        };
    }

    protected String tableAccess(String qrToken) throws Exception {
        return tableAccess(qrToken, TABLE_GUEST_PHONE);
    }

    /** Sends the table access token, as the guest's QR page does. */
    protected static RequestPostProcessor tableGuest(String accessToken) {
        return request -> {
            request.addHeader(TableGuestAccessService.HEADER, accessToken);
            return request;
        };
    }

    protected String accessToken(UserEntity user) {
        return jwtService.generateAccessToken(user.getId(), user.getRole());
    }

    protected String expiredAccessToken(UserEntity user) {
        return jwtService.generateAccessTokenWithTtl(user.getId(), user.getRole(), Duration.ofSeconds(-5));
    }
}
