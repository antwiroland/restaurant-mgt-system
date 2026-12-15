package com.restaurantmanager.core.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.store.common.ApprovalMode;
import com.restaurantmanager.core.store.common.StoreSettingsEntity;
import com.restaurantmanager.core.store.common.StoreSettingsRepository;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.order.OrderType;
import com.restaurantmanager.core.profile.RestaurantProfileService;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Reads and changes the Settings sections for the admin dashboard: access checks, backend validation, optimistic
 * versioning, secrets kept unless replaced (and never returned), cache eviction so the change applies at once, and an
 * audit entry naming what changed (secret values are never written to the audit log).
 */
@Service
public class SettingsAdminService {
    private static final Set<String> CHANNELS = Set.of("card", "mobile_money", "bank", "ussd", "bank_transfer", "qr");
    private static final List<String> DAYS = List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN");

    private final SettingsAccessService accessService;
    private final SettingsService settings;
    private final MailSettingsRepository mailRepo;
    private final PaymentSettingsRepository paymentRepo;
    private final OrderSettingsRepository orderRepo;
    private final TableSettingsRepository tableRepo;
    private final LoyaltySettingsRepository loyaltyRepo;
    private final HrSettingsRepository hrRepo;
    private final InventorySettingsRepository inventoryRepo;
    private final EmailSettingsRepository emailRepo;
    private final EmailTemplateRepository templateRepo;
    private final NotificationSettingsRepository notificationRepo;
    private final PayrollSettingsRepository payrollRepo;
    private final StoreSettingsRepository storeRepo;
    private final BranchRepository branches;
    private final UserRepository users;
    private final RestaurantProfileService profile;
    private final AuditService audit;
    private final ObjectMapper mapper;
    private final String publicWebUrl;

    public SettingsAdminService(SettingsAccessService accessService, SettingsService settings, MailSettingsRepository mailRepo,
                                PaymentSettingsRepository paymentRepo, OrderSettingsRepository orderRepo,
                                TableSettingsRepository tableRepo, LoyaltySettingsRepository loyaltyRepo, HrSettingsRepository hrRepo,
                                InventorySettingsRepository inventoryRepo, EmailSettingsRepository emailRepo,
                                EmailTemplateRepository templateRepo, NotificationSettingsRepository notificationRepo,
                                PayrollSettingsRepository payrollRepo, StoreSettingsRepository storeRepo, BranchRepository branches, UserRepository users,
                                RestaurantProfileService profile, AuditService audit, ObjectMapper mapper,
                                @Value("${app.public-web-url:http://localhost:3000}") String publicWebUrl) {
        this.accessService = accessService;
        this.settings = settings;
        this.mailRepo = mailRepo;
        this.paymentRepo = paymentRepo;
        this.orderRepo = orderRepo;
        this.tableRepo = tableRepo;
        this.loyaltyRepo = loyaltyRepo;
        this.hrRepo = hrRepo;
        this.inventoryRepo = inventoryRepo;
        this.emailRepo = emailRepo;
        this.templateRepo = templateRepo;
        this.notificationRepo = notificationRepo;
        this.payrollRepo = payrollRepo;
        this.storeRepo = storeRepo;
        this.branches = branches;
        this.users = users;
        this.profile = profile;
        this.audit = audit;
        this.mapper = mapper;
        this.publicWebUrl = publicWebUrl.replaceAll("/+$", "");
    }

    // ================================================================== overview

    public record SectionAccess(String key, String label, boolean sensitive, boolean canView, boolean canManage, boolean branchOverrides) {
    }

    public record Overview(List<SectionAccess> sections, boolean canManageAccess) {
    }

    @Transactional(readOnly = true)
    public Overview overview(UserPrincipal principal) {
        SettingsAccessService.Access a = accessService.access(principal);
        List<SectionAccess> list = Arrays.stream(SettingsSection.values())
                .map(s -> new SectionAccess(s.key(), s.label(), s.sensitive(), a.canView(s), a.canManage(s),
                        SettingsAccessService.BRANCH_SECTIONS.contains(s)))
                .toList();
        return new Overview(list, a.admin());
    }

    @Transactional(readOnly = true)
    public void requireManage(UserPrincipal principal, SettingsSection section) {
        accessService.access(principal).requireManage(section);
    }

    /** Who last changed a section, and the version to send back with the next change. */
    public record Meta(long version, Instant updatedAt, String updatedBy) {
    }

    private Meta meta(SettingsRow row, boolean exists) {
        if (!exists) return new Meta(0, null, null);
        String who = row.getUpdatedBy() == null ? null : users.findById(row.getUpdatedBy()).map(UserEntity::getName).orElse(null);
        return new Meta(row.getVersion(), row.getUpdatedAt(), who);
    }

    private static void checkVersion(SettingsRow row, boolean exists, Long expected) {
        if (exists && expected != null && expected != row.getVersion()) {
            throw new ApiException(409, "These settings were changed by someone else. Reload them and make your change again.");
        }
    }

    // ================================================================== mail

    public record MailView(boolean enabled, String host, int port, String username, boolean passwordSet, boolean auth, String security,
                           String fromAddress, String fromName, String replyTo, Meta meta) {
    }

    public record MailRequest(@NotNull Boolean enabled, @Size(max = 255) String host, @NotNull @Min(1) @Max(65535) Integer port,
                              @Size(max = 255) String username, @Size(max = 500) String password, Boolean clearPassword,
                              @NotNull Boolean auth, @NotNull @Pattern(regexp = "NONE|STARTTLS|SSL") String security,
                              @NotBlank @Email @Size(max = 255) String fromAddress, @Size(max = 120) String fromName,
                              @Email @Size(max = 255) String replyTo, Long version) {
    }

    @Transactional(readOnly = true)
    public MailView mail(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.MAIL);
        return mailView();
    }

    private MailView mailView() {
        var found = mailRepo.findById(1);
        MailSettingsEntity e = found.orElseGet(MailSettingsEntity::new);
        return new MailView(e.isEnabled(), e.getHost(), e.getPort(), e.getUsername(), e.getPassword() != null, e.isAuth(), e.getSecurity(),
                e.getFromAddress() == null ? "no-reply@restaurant.local" : e.getFromAddress(), e.getFromName(), e.getReplyTo(),
                meta(e, found.isPresent()));
    }

    @Transactional
    public MailView updateMail(UserPrincipal principal, MailRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.MAIL);
        var found = mailRepo.findById(1);
        MailSettingsEntity e = found.orElseGet(MailSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        EffectiveSettings.Mail candidate = mailCandidate(r, e.getPassword());
        if (candidate.enabled() && candidate.host() == null) throw new ApiException(400, "Enter the SMTP host to switch mail on");
        if (candidate.enabled() && candidate.auth() && candidate.username() == null) {
            throw new ApiException(400, "Enter the SMTP username, or switch authentication off");
        }
        Map<String, Object> before = snapshot(mailView());
        boolean secretChanged = applySecret(r.password(), r.clearPassword(), e::setPassword);
        e.setEnabled(r.enabled());
        e.setHost(trim(r.host()));
        e.setPort(r.port());
        e.setUsername(trim(r.username()));
        e.setAuth(r.auth());
        e.setSecurity(r.security());
        e.setFromAddress(r.fromAddress().trim());
        e.setFromName(trim(r.fromName()));
        e.setReplyTo(trim(r.replyTo()));
        e.setUpdatedBy(a.userId());
        mailRepo.saveAndFlush(e);
        settings.evict();
        MailView after = mailView();
        logChange(a, SettingsSection.MAIL, null, before, snapshot(after), secretChanged ? List.of("password") : List.of());
        return after;
    }

    /** The values on the form, using the saved password unless a new one was typed. */
    public EffectiveSettings.Mail mailCandidate(MailRequest r, String savedPassword) {
        String password = Boolean.TRUE.equals(r.clearPassword()) ? null
                : (r.password() != null && !r.password().isBlank() ? r.password() : savedPassword);
        return new EffectiveSettings.Mail(r.enabled(), trim(r.host()), r.port(), trim(r.username()), password, r.auth(), r.security(),
                r.fromAddress().trim(), trim(r.fromName()), trim(r.replyTo()), -1);
    }

    @Transactional(readOnly = true)
    public EffectiveSettings.Mail mailForTest(UserPrincipal principal, MailRequest r) {
        accessService.access(principal).requireManage(SettingsSection.MAIL);
        EffectiveSettings.Mail candidate = mailCandidate(r, mailRepo.findById(1).map(MailSettingsEntity::getPassword).orElse(null));
        if (candidate.host() == null) throw new ApiException(400, "Enter the SMTP host first");
        return candidate;
    }

    // ================================================================== payments

    public record PaymentsView(String gateway, String paystackEnvironment, String paystackPublicKey, boolean paystackSecretKeySet,
                               String callbackUrl, boolean cashEnabled, boolean mobileMoneyEnabled, boolean cardEnabled,
                               List<String> onlineChannels, boolean requireOpenShiftForCash, int pendingCheckAfterMinutes,
                               String currency, String webhookUrl, Meta meta) {
    }

    public record PaymentsRequest(@NotNull @Pattern(regexp = "SIMULATED|PAYSTACK") String gateway,
                                  @NotNull @Pattern(regexp = "TEST|LIVE") String paystackEnvironment,
                                  @Size(max = 255) String paystackPublicKey, @Size(max = 255) String paystackSecretKey,
                                  Boolean clearPaystackSecretKey, @Size(max = 500) @Pattern(regexp = "^$|^https?://.+") String callbackUrl,
                                  @NotNull Boolean cashEnabled, @NotNull Boolean mobileMoneyEnabled, @NotNull Boolean cardEnabled,
                                  @NotNull List<String> onlineChannels, @NotNull Boolean requireOpenShiftForCash,
                                  @NotNull @Min(1) @Max(1440) Integer pendingCheckAfterMinutes, Long version) {
    }

    @Transactional(readOnly = true)
    public PaymentsView payments(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.PAYMENTS);
        return paymentsView();
    }

    private PaymentsView paymentsView() {
        var found = paymentRepo.findById(1);
        PaymentSettingsEntity e = found.orElseGet(PaymentSettingsEntity::new);
        return new PaymentsView(e.getGateway(), e.getPaystackEnvironment(), e.getPaystackPublicKey(), e.getPaystackSecretKey() != null,
                e.getCallbackUrl(), e.isCashEnabled(), e.isMobileMoneyEnabled(), e.isCardEnabled(), SettingsService.csv(e.getOnlineChannels()),
                e.isRequireOpenShiftForCash(), e.getPendingCheckAfterMinutes(), profile.currency(),
                publicWebUrl + "/api/rm/payments/webhook", meta(e, found.isPresent()));
    }

    @Transactional
    public PaymentsView updatePayments(UserPrincipal principal, PaymentsRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.PAYMENTS);
        var found = paymentRepo.findById(1);
        PaymentSettingsEntity e = found.orElseGet(PaymentSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        String secret = Boolean.TRUE.equals(r.clearPaystackSecretKey()) ? null
                : (r.paystackSecretKey() != null && !r.paystackSecretKey().isBlank() ? r.paystackSecretKey().trim() : e.getPaystackSecretKey());
        String expectedPrefix = "LIVE".equals(r.paystackEnvironment()) ? "_live_" : "_test_";
        if ("PAYSTACK".equals(r.gateway())) {
            if (secret == null) throw new ApiException(400, "Enter the Paystack secret key to use Paystack");
            if (!secret.startsWith("sk" + expectedPrefix)) {
                throw new ApiException(400, "The secret key must start with sk" + expectedPrefix + " for " + r.paystackEnvironment().toLowerCase(Locale.ROOT) + " mode");
            }
        }
        String publicKey = trim(r.paystackPublicKey());
        if (publicKey != null && !publicKey.startsWith("pk" + expectedPrefix)) {
            throw new ApiException(400, "The public key must start with pk" + expectedPrefix + " for " + r.paystackEnvironment().toLowerCase(Locale.ROOT) + " mode");
        }
        if (!r.cashEnabled() && !r.mobileMoneyEnabled() && !r.cardEnabled()) throw new ApiException(400, "Keep at least one payment method on");
        List<String> channels = r.onlineChannels().stream().map(c -> c.trim().toLowerCase(Locale.ROOT)).distinct().toList();
        if (channels.isEmpty() || !CHANNELS.containsAll(channels)) {
            throw new ApiException(400, "Online channels must be one or more of " + String.join(", ", CHANNELS.stream().sorted().toList()));
        }
        Map<String, Object> before = snapshot(paymentsView());
        boolean secretChanged = !Objects.equals(secret, e.getPaystackSecretKey());
        e.setPaystackSecretKey(secret);
        e.setGateway(r.gateway());
        e.setPaystackEnvironment(r.paystackEnvironment());
        e.setPaystackPublicKey(publicKey);
        e.setCallbackUrl(trim(r.callbackUrl()));
        e.setCashEnabled(r.cashEnabled());
        e.setMobileMoneyEnabled(r.mobileMoneyEnabled());
        e.setCardEnabled(r.cardEnabled());
        e.setOnlineChannels(String.join(",", channels));
        e.setRequireOpenShiftForCash(r.requireOpenShiftForCash());
        e.setPendingCheckAfterMinutes(r.pendingCheckAfterMinutes());
        e.setUpdatedBy(a.userId());
        paymentRepo.saveAndFlush(e);
        settings.evict();
        PaymentsView after = paymentsView();
        logChange(a, SettingsSection.PAYMENTS, null, before, snapshot(after), secretChanged ? List.of("paystackSecretKey") : List.of());
        return after;
    }

    // ================================================================== orders (organisation + branch overrides)

    public record BranchOverride(UUID branchId, String branchName) {
    }

    public record OrdersValues(Boolean acceptingOnlineOrders, String pausedMessage, Boolean pickupEnabled, Boolean deliveryEnabled,
                               BigDecimal minimumOrderAmount, Boolean customerCanCancelPending, Integer unpaidPickupExpiryMinutes,
                               Integer groupOrderIdleExpiryHours, Integer feedbackWindowDays, UUID defaultBranchId) {
    }

    public record OrdersView(UUID branchId, String branchName, OrdersValues values, EffectiveSettings.Orders effective,
                             List<BranchOverride> overrides, Meta meta) {
    }

    public record OrdersRequest(UUID branchId, Boolean acceptingOnlineOrders, @Size(max = 300) String pausedMessage, Boolean pickupEnabled,
                                Boolean deliveryEnabled, @DecimalMin("0") BigDecimal minimumOrderAmount, Boolean customerCanCancelPending,
                                @Min(5) @Max(1440) Integer unpaidPickupExpiryMinutes, @Min(1) @Max(168) Integer groupOrderIdleExpiryHours,
                                @Min(1) @Max(90) Integer feedbackWindowDays, UUID defaultBranchId, Long version) {
    }

    @Transactional(readOnly = true)
    public OrdersView orders(UserPrincipal principal, UUID branchId) {
        accessService.access(principal).requireView(SettingsSection.ORDERS);
        return ordersView(branchId);
    }

    private OrdersView ordersView(UUID branchId) {
        String branchName = branchId == null ? null : branchName(branchId);
        var found = branchId == null ? orderRepo.findFirstByBranchIdIsNull() : orderRepo.findByBranchId(branchId);
        OrderSettingsEntity e = found.orElse(null);
        OrdersValues values;
        if (e == null) {
            EffectiveSettings.Orders d = SettingsService.DEFAULT_ORDERS;
            values = branchId == null ? new OrdersValues(d.acceptingOnlineOrders(), d.pausedMessage(), d.pickupEnabled(), d.deliveryEnabled(),
                    d.minimumOrderAmount(), d.customerCanCancelPending(), d.unpaidPickupExpiryMinutes(), d.groupOrderIdleExpiryHours(),
                    d.feedbackWindowDays(), d.defaultBranchId())
                    : new OrdersValues(null, null, null, null, null, null, null, null, null, null);
        } else {
            values = new OrdersValues(e.getAcceptingOnlineOrders(), e.getPausedMessage(), e.getPickupEnabled(), e.getDeliveryEnabled(),
                    e.getMinimumOrderAmount(), e.getCustomerCanCancelPending(), e.getUnpaidPickupExpiryMinutes(),
                    e.getGroupOrderIdleExpiryHours(), e.getFeedbackWindowDays(), e.getDefaultBranchId());
        }
        List<BranchOverride> overrides = orderRepo.findByBranchIdIsNotNull().stream()
                .map(o -> new BranchOverride(o.getBranchId(), branchName(o.getBranchId()))).toList();
        return new OrdersView(branchId, branchName, values, settings.orders(branchId), overrides,
                e == null ? new Meta(0, null, null) : meta(e, true));
    }

    @Transactional
    public OrdersView updateOrders(UserPrincipal principal, OrdersRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManageScope(SettingsSection.ORDERS, r.branchId());
        if (r.branchId() != null) branchName(r.branchId());
        boolean org = r.branchId() == null;
        if (org) {
            requireAll("organisation order settings", r.acceptingOnlineOrders(), r.pickupEnabled(), r.deliveryEnabled(), r.minimumOrderAmount(),
                    r.customerCanCancelPending(), r.unpaidPickupExpiryMinutes(), r.groupOrderIdleExpiryHours(), r.feedbackWindowDays());
            if (r.defaultBranchId() != null) {
                BranchEntity b = branches.findById(r.defaultBranchId()).orElseThrow(() -> new ApiException(400, "Default branch not found"));
                if (!b.isActive()) throw new ApiException(400, "The default branch for customer orders must be active");
            }
        } else if (r.unpaidPickupExpiryMinutes() != null || r.groupOrderIdleExpiryHours() != null || r.feedbackWindowDays() != null
                || r.defaultBranchId() != null) {
            throw new ApiException(400, "Expiry times, the feedback window and the default branch apply to the whole restaurant");
        }
        var found = org ? orderRepo.findFirstByBranchIdIsNull() : orderRepo.findByBranchId(r.branchId());
        OrderSettingsEntity e = found.orElseGet(() -> {
            OrderSettingsEntity fresh = new OrderSettingsEntity();
            fresh.setBranchId(r.branchId());
            return fresh;
        });
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = snapshot(ordersView(r.branchId()).values());
        e.setAcceptingOnlineOrders(r.acceptingOnlineOrders());
        e.setPausedMessage(trim(r.pausedMessage()));
        e.setPickupEnabled(r.pickupEnabled());
        e.setDeliveryEnabled(r.deliveryEnabled());
        e.setMinimumOrderAmount(r.minimumOrderAmount());
        e.setCustomerCanCancelPending(r.customerCanCancelPending());
        e.setUnpaidPickupExpiryMinutes(r.unpaidPickupExpiryMinutes());
        e.setGroupOrderIdleExpiryHours(r.groupOrderIdleExpiryHours());
        e.setFeedbackWindowDays(r.feedbackWindowDays());
        e.setDefaultBranchId(org ? r.defaultBranchId() : null);
        e.setUpdatedBy(a.userId());
        orderRepo.saveAndFlush(e);
        settings.evict();
        OrdersView after = ordersView(r.branchId());
        logChange(a, SettingsSection.ORDERS, r.branchId(), before, snapshot(after.values()), List.of());
        return after;
    }

    @Transactional
    public void removeOrdersOverride(UserPrincipal principal, UUID branchId) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManageScope(SettingsSection.ORDERS, branchId);
        orderRepo.findByBranchId(branchId).ifPresent(e -> {
            orderRepo.delete(e);
            orderRepo.flush();
            settings.evict();
            logRaw(a, SettingsSection.ORDERS, branchId, Map.of("override", "removed"));
        });
    }

    // ================================================================== tables (organisation + branch overrides)

    public record TablesValues(Boolean qrOrderingEnabled, Boolean onlineReservationsEnabled, Integer reservationHoldBeforeMinutes,
                               Integer reservationNoShowAfterMinutes, Integer servedUnpaidAlertMinutes, Integer billWaitingAlertMinutes) {
    }

    public record TablesView(UUID branchId, String branchName, TablesValues values, EffectiveSettings.Tables effective,
                             List<BranchOverride> overrides, Meta meta) {
    }

    public record TablesRequest(UUID branchId, Boolean qrOrderingEnabled, Boolean onlineReservationsEnabled,
                                @Min(0) @Max(720) Integer reservationHoldBeforeMinutes, @Min(5) @Max(720) Integer reservationNoShowAfterMinutes,
                                @Min(1) @Max(600) Integer servedUnpaidAlertMinutes, @Min(1) @Max(600) Integer billWaitingAlertMinutes,
                                Long version) {
    }

    @Transactional(readOnly = true)
    public TablesView tables(UserPrincipal principal, UUID branchId) {
        accessService.access(principal).requireView(SettingsSection.TABLES);
        return tablesView(branchId);
    }

    private TablesView tablesView(UUID branchId) {
        String branchName = branchId == null ? null : branchName(branchId);
        var found = branchId == null ? tableRepo.findFirstByBranchIdIsNull() : tableRepo.findByBranchId(branchId);
        TableSettingsEntity e = found.orElse(null);
        TablesValues values;
        if (e == null) {
            EffectiveSettings.Tables d = SettingsService.DEFAULT_TABLES;
            values = branchId == null ? new TablesValues(d.qrOrderingEnabled(), d.onlineReservationsEnabled(), d.reservationHoldBeforeMinutes(),
                    d.reservationNoShowAfterMinutes(), d.servedUnpaidAlertMinutes(), d.billWaitingAlertMinutes())
                    : new TablesValues(null, null, null, null, null, null);
        } else {
            values = new TablesValues(e.getQrOrderingEnabled(), e.getOnlineReservationsEnabled(), e.getReservationHoldBeforeMinutes(),
                    e.getReservationNoShowAfterMinutes(), e.getServedUnpaidAlertMinutes(), e.getBillWaitingAlertMinutes());
        }
        List<BranchOverride> overrides = tableRepo.findByBranchIdIsNotNull().stream()
                .map(o -> new BranchOverride(o.getBranchId(), branchName(o.getBranchId()))).toList();
        return new TablesView(branchId, branchName, values, settings.tables(branchId), overrides,
                e == null ? new Meta(0, null, null) : meta(e, true));
    }

    @Transactional
    public TablesView updateTables(UserPrincipal principal, TablesRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManageScope(SettingsSection.TABLES, r.branchId());
        if (r.branchId() != null) branchName(r.branchId());
        if (r.branchId() == null) {
            requireAll("organisation table settings", r.qrOrderingEnabled(), r.onlineReservationsEnabled(), r.reservationHoldBeforeMinutes(),
                    r.reservationNoShowAfterMinutes(), r.servedUnpaidAlertMinutes(), r.billWaitingAlertMinutes());
        }
        var found = r.branchId() == null ? tableRepo.findFirstByBranchIdIsNull() : tableRepo.findByBranchId(r.branchId());
        TableSettingsEntity e = found.orElseGet(() -> {
            TableSettingsEntity fresh = new TableSettingsEntity();
            fresh.setBranchId(r.branchId());
            return fresh;
        });
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = snapshot(tablesView(r.branchId()).values());
        e.setQrOrderingEnabled(r.qrOrderingEnabled());
        e.setOnlineReservationsEnabled(r.onlineReservationsEnabled());
        e.setReservationHoldBeforeMinutes(r.reservationHoldBeforeMinutes());
        e.setReservationNoShowAfterMinutes(r.reservationNoShowAfterMinutes());
        e.setServedUnpaidAlertMinutes(r.servedUnpaidAlertMinutes());
        e.setBillWaitingAlertMinutes(r.billWaitingAlertMinutes());
        e.setUpdatedBy(a.userId());
        tableRepo.saveAndFlush(e);
        settings.evict();
        TablesView after = tablesView(r.branchId());
        logChange(a, SettingsSection.TABLES, r.branchId(), before, snapshot(after.values()), List.of());
        return after;
    }

    @Transactional
    public void removeTablesOverride(UserPrincipal principal, UUID branchId) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManageScope(SettingsSection.TABLES, branchId);
        tableRepo.findByBranchId(branchId).ifPresent(e -> {
            tableRepo.delete(e);
            tableRepo.flush();
            settings.evict();
            logRaw(a, SettingsSection.TABLES, branchId, Map.of("override", "removed"));
        });
    }

    // ================================================================== loyalty

    public record LoyaltyView(boolean enabled, int pointsPerUnit, BigDecimal pointValue, int minRedeemPoints, int maxRedeemPercent,
                              List<String> eligibleOrderTypes, boolean notifyOnEarn, String currency, Meta meta) {
    }

    public record LoyaltyRequest(@NotNull Boolean enabled, @NotNull @Min(0) @Max(1000) Integer pointsPerUnit,
                                 @NotNull @DecimalMin(value = "0.0001") BigDecimal pointValue, @NotNull @Min(0) Integer minRedeemPoints,
                                 @NotNull @Min(0) @Max(100) Integer maxRedeemPercent, @NotNull List<String> eligibleOrderTypes,
                                 @NotNull Boolean notifyOnEarn, Long version) {
    }

    @Transactional(readOnly = true)
    public LoyaltyView loyalty(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.LOYALTY);
        return loyaltyView();
    }

    private LoyaltyView loyaltyView() {
        var found = loyaltyRepo.findById(1);
        LoyaltySettingsEntity e = found.orElseGet(LoyaltySettingsEntity::new);
        return new LoyaltyView(e.isEnabled(), e.getPointsPerUnit(), e.getPointValue(), e.getMinRedeemPoints(), e.getMaxRedeemPercent(),
                SettingsService.csv(e.getEligibleOrderTypes()), e.isNotifyOnEarn(), profile.currency(), meta(e, found.isPresent()));
    }

    @Transactional
    public LoyaltyView updateLoyalty(UserPrincipal principal, LoyaltyRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.LOYALTY);
        var found = loyaltyRepo.findById(1);
        LoyaltySettingsEntity e = found.orElseGet(LoyaltySettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        List<String> types = new ArrayList<>();
        for (String t : r.eligibleOrderTypes()) {
            try {
                String name = OrderType.valueOf(t.trim().toUpperCase(Locale.ROOT)).name();
                if (!types.contains(name)) types.add(name);
            } catch (IllegalArgumentException ex) {
                throw new ApiException(400, "Unknown order type " + t);
            }
        }
        if (r.enabled() && types.isEmpty()) throw new ApiException(400, "Choose at least one order type that earns points");
        if (r.pointValue().scale() > 4) throw new ApiException(400, "Point value can have at most 4 decimal places");
        Map<String, Object> before = snapshot(loyaltyView());
        e.setEnabled(r.enabled());
        e.setPointsPerUnit(r.pointsPerUnit());
        e.setPointValue(r.pointValue());
        e.setMinRedeemPoints(r.minRedeemPoints());
        e.setMaxRedeemPercent(r.maxRedeemPercent());
        e.setEligibleOrderTypes(String.join(",", types));
        e.setNotifyOnEarn(r.notifyOnEarn());
        e.setUpdatedBy(a.userId());
        loyaltyRepo.saveAndFlush(e);
        settings.evict();
        LoyaltyView after = loyaltyView();
        logChange(a, SettingsSection.LOYALTY, null, before, snapshot(after), List.of());
        return after;
    }

    // ================================================================== HR

    public record HrView(int clockPinMaxAttempts, int clockPinLockoutMinutes, List<String> leaveNonWorkingDays, Meta meta) {
    }

    public record HrRequest(@NotNull @Min(3) @Max(20) Integer clockPinMaxAttempts, @NotNull @Min(1) @Max(1440) Integer clockPinLockoutMinutes,
                            @NotNull List<String> leaveNonWorkingDays, Long version) {
    }

    @Transactional(readOnly = true)
    public HrView hr(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.HR);
        return hrView();
    }

    private HrView hrView() {
        var found = hrRepo.findById(1);
        HrSettingsEntity e = found.orElseGet(HrSettingsEntity::new);
        return new HrView(e.getClockPinMaxAttempts(), e.getClockPinLockoutMinutes(), SettingsService.csv(e.getLeaveNonWorkingDays()),
                meta(e, found.isPresent()));
    }

    @Transactional
    public HrView updateHr(UserPrincipal principal, HrRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.HR);
        var found = hrRepo.findById(1);
        HrSettingsEntity e = found.orElseGet(HrSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        List<String> days = new ArrayList<>();
        for (String d : r.leaveNonWorkingDays()) {
            String key = d.trim().toUpperCase(Locale.ROOT);
            if (!DAYS.contains(key)) throw new ApiException(400, "Unknown day " + d + " (use MON..SUN)");
            if (!days.contains(key)) days.add(key);
        }
        if (days.size() == 7) throw new ApiException(400, "At least one day of the week must be a working day");
        days.sort(java.util.Comparator.comparingInt(DAYS::indexOf));
        Map<String, Object> before = snapshot(hrView());
        e.setClockPinMaxAttempts(r.clockPinMaxAttempts());
        e.setClockPinLockoutMinutes(r.clockPinLockoutMinutes());
        e.setLeaveNonWorkingDays(String.join(",", days));
        e.setUpdatedBy(a.userId());
        hrRepo.saveAndFlush(e);
        settings.evict();
        HrView after = hrView();
        logChange(a, SettingsSection.HR, null, before, snapshot(after), List.of());
        return after;
    }

    // ================================================================== inventory

    public record InventoryView(boolean blockWhenInsufficient, Meta meta) {
    }

    public record InventoryRequest(@NotNull Boolean blockWhenInsufficient, Long version) {
    }

    @Transactional(readOnly = true)
    public InventoryView inventory(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.INVENTORY);
        return inventoryView();
    }

    private InventoryView inventoryView() {
        var found = inventoryRepo.findById(1);
        InventorySettingsEntity e = found.orElseGet(InventorySettingsEntity::new);
        return new InventoryView(e.isBlockWhenInsufficient(), meta(e, found.isPresent()));
    }

    @Transactional
    public InventoryView updateInventory(UserPrincipal principal, InventoryRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.INVENTORY);
        var found = inventoryRepo.findById(1);
        InventorySettingsEntity e = found.orElseGet(InventorySettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = snapshot(inventoryView());
        e.setBlockWhenInsufficient(r.blockWhenInsufficient());
        e.setUpdatedBy(a.userId());
        inventoryRepo.saveAndFlush(e);
        settings.evict();
        InventoryView after = inventoryView();
        logChange(a, SettingsSection.INVENTORY, null, before, snapshot(after), List.of());
        return after;
    }

    // ================================================================== store

    public record StoreView(String requisitionApprovalMode, boolean requireDepartmentEndorsement, boolean allowSelfApproval,
                            boolean requireSignedWaybill, int defaultReturnDays, int expiryWarningDays, Meta meta) {
    }

    public record StoreRequest(@NotNull ApprovalMode requisitionApprovalMode, @NotNull Boolean requireDepartmentEndorsement,
                               @NotNull Boolean allowSelfApproval, @NotNull Boolean requireSignedWaybill,
                               @NotNull @Min(0) @Max(365) Integer defaultReturnDays, @NotNull @Min(0) @Max(365) Integer expiryWarningDays,
                               Long version) {
    }

    @Transactional(readOnly = true)
    public StoreView store(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.STORE);
        return storeView();
    }

    private StoreView storeView() {
        var found = storeRepo.findById(StoreSettingsEntity.SINGLETON_ID);
        StoreSettingsEntity e = found.orElseGet(StoreSettingsEntity::new);
        return new StoreView(e.getRequisitionApprovalMode().name(), e.isRequireDepartmentEndorsement(), e.isAllowSelfApproval(),
                e.isRequireSignedWaybill(), e.getDefaultReturnDays(), e.getExpiryWarningDays(), meta(e, found.isPresent()));
    }

    /**
     * Store rules, including who approves requisitions. A new approval mode applies to requisitions submitted from now on;
     * each requisition keeps the mode it was submitted under, so nothing in progress changes. Audited with before and after.
     */
    @Transactional
    public StoreView updateStore(UserPrincipal principal, StoreRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.STORE);
        var found = storeRepo.findById(StoreSettingsEntity.SINGLETON_ID);
        StoreSettingsEntity e = found.orElseGet(StoreSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = snapshot(storeView());
        e.setRequisitionApprovalMode(r.requisitionApprovalMode());
        e.setRequireDepartmentEndorsement(r.requireDepartmentEndorsement());
        e.setAllowSelfApproval(r.allowSelfApproval());
        e.setRequireSignedWaybill(r.requireSignedWaybill());
        e.setDefaultReturnDays(r.defaultReturnDays());
        e.setExpiryWarningDays(r.expiryWarningDays());
        e.setUpdatedBy(a.userId());
        storeRepo.saveAndFlush(e);
        StoreView after = storeView();
        logChange(a, SettingsSection.STORE, null, before, snapshot(after), List.of());
        return after;
    }

    // ================================================================== email

    public record TemplateView(String type, String label, String audience, List<String> placeholders, boolean enabled, String subject,
                               String body, boolean customised) {
    }

    public record EmailView(boolean enabled, String staffCopyAddress, boolean mailDelivering, List<TemplateView> templates, Meta meta) {
    }

    public record EmailRequest(@NotNull Boolean enabled, @Email @Size(max = 255) String staffCopyAddress, Long version) {
    }

    public record TemplateRequest(@NotNull Boolean enabled, @NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 10000) String body) {
    }

    @Transactional(readOnly = true)
    public EmailView email(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.EMAIL);
        return emailView();
    }

    private EmailView emailView() {
        var found = emailRepo.findById(1);
        EmailSettingsEntity e = found.orElseGet(EmailSettingsEntity::new);
        List<TemplateView> list = Arrays.stream(EmailTemplateType.values()).map(this::templateView).toList();
        return new EmailView(e.isEnabled(), e.getStaffCopyAddress(), settings.mail().usable(), list, meta(e, found.isPresent()));
    }

    private TemplateView templateView(EmailTemplateType t) {
        EmailTemplateEntity custom = templateRepo.findById(t.name()).orElse(null);
        return new TemplateView(t.name(), t.label(), t.audience(), t.placeholders(), custom == null || custom.isEnabled(),
                custom == null ? t.defaultSubject() : custom.getSubject(), custom == null ? t.defaultBody() : custom.getBody(), custom != null);
    }

    @Transactional
    public EmailView updateEmail(UserPrincipal principal, EmailRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.EMAIL);
        var found = emailRepo.findById(1);
        EmailSettingsEntity e = found.orElseGet(EmailSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = Map.of("enabled", e.isEnabled(), "staffCopyAddress", String.valueOf(e.getStaffCopyAddress()));
        e.setEnabled(r.enabled());
        e.setStaffCopyAddress(trim(r.staffCopyAddress()));
        e.setUpdatedBy(a.userId());
        emailRepo.saveAndFlush(e);
        settings.evict();
        logChange(a, SettingsSection.EMAIL, null, before,
                Map.of("enabled", e.isEnabled(), "staffCopyAddress", String.valueOf(e.getStaffCopyAddress())), List.of());
        return emailView();
    }

    @Transactional
    public TemplateView updateTemplate(UserPrincipal principal, String type, TemplateRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.EMAIL);
        EmailTemplateType t = templateType(type);
        TemplatedEmailService.validate(t, r.subject(), r.body());
        EmailTemplateEntity e = templateRepo.findById(t.name()).orElseGet(() -> {
            EmailTemplateEntity fresh = new EmailTemplateEntity();
            fresh.setTemplateType(t.name());
            return fresh;
        });
        e.setEnabled(r.enabled());
        e.setSubject(r.subject().trim());
        e.setBody(r.body());
        e.setUpdatedBy(a.userId());
        templateRepo.saveAndFlush(e);
        logRaw(a, SettingsSection.EMAIL, null, Map.of("template", t.name(), "enabled", r.enabled()));
        return templateView(t);
    }

    @Transactional
    public TemplateView resetTemplate(UserPrincipal principal, String type) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.EMAIL);
        EmailTemplateType t = templateType(type);
        if (templateRepo.existsById(t.name())) {
            templateRepo.deleteById(t.name());
            templateRepo.flush();
            logRaw(a, SettingsSection.EMAIL, null, Map.of("template", t.name(), "reset", true));
        }
        return templateView(t);
    }

    /** Shows the template filled with example values (without saving or sending). */
    public TemplatedEmailService.Rendered previewTemplate(UserPrincipal principal, String type, TemplateRequest r) {
        accessService.access(principal).requireView(SettingsSection.EMAIL);
        EmailTemplateType t = templateType(type);
        TemplatedEmailService.validate(t, r.subject(), r.body());
        Map<String, String> sample = new LinkedHashMap<>();
        Map<String, String> examples = Map.ofEntries(Map.entry("venue", profile.displayName()), Map.entry("reference", "R-1042"),
                Map.entry("partySize", "4"), Map.entry("when", "Fri 12 Dec, 7:30 PM"), Map.entry("code", "ABCD-2345"),
                Map.entry("manageUrl", publicWebUrl + "/reserve/manage"), Map.entry("table", "T5"), Map.entry("customerName", "Ama"),
                Map.entry("orderNumber", "ORD-000123"), Map.entry("orderType", "pickup"), Map.entry("total", profile.currency() + " 85.00"),
                Map.entry("trackingUrl", publicWebUrl + "/track"), Map.entry("amount", profile.currency() + " 85.00"),
                Map.entry("method", "Mobile Money"), Map.entry("reason", "Item unavailable"), Map.entry("employeeName", "Kwesi"),
                Map.entry("period", "November 2026"), Map.entry("payDate", "30 Nov 2026"));
        t.placeholders().forEach(p -> sample.put(p, examples.getOrDefault(p, p)));
        return TemplatedEmailService.render(r.subject(), r.body(), sample);
    }

    private static EmailTemplateType templateType(String type) {
        try {
            return EmailTemplateType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            throw new ApiException(404, "Unknown email template");
        }
    }

    // ================================================================== notifications

    public record NotificationsView(String pushProvider, boolean expoAccessTokenSet, String smsProvider, String smsSenderId,
                                    String hubtelClientId, boolean hubtelClientSecretSet, boolean arkeselApiKeySet,
                                    String whatsappProvider, boolean whatsappAccessTokenSet, String whatsappPhoneNumberId,
                                    String whatsappTemplateName, String whatsappTemplateLanguage, String defaultCountryCode,
                                    boolean ordersPush, boolean reservationsPush, boolean reservationMessages, boolean paymentsPush,
                                    boolean inventoryAlerts, boolean hrPush, boolean payrollPush, Meta meta) {
    }

    public record NotificationsRequest(@NotNull @Pattern(regexp = "LOG|EXPO") String pushProvider, @Size(max = 500) String expoAccessToken,
                                       Boolean clearExpoAccessToken, @NotNull @Pattern(regexp = "LOG|HUBTEL|ARKESEL") String smsProvider,
                                       @NotBlank @Pattern(regexp = "^[A-Za-z0-9 ]{1,11}$", message = "Sender ID: up to 11 letters or digits") String smsSenderId,
                                       @Size(max = 255) String hubtelClientId, @Size(max = 500) String hubtelClientSecret,
                                       Boolean clearHubtelClientSecret, @Size(max = 500) String arkeselApiKey, Boolean clearArkeselApiKey,
                                       @NotNull @Pattern(regexp = "LOG|META") String whatsappProvider, @Size(max = 1000) String whatsappAccessToken,
                                       Boolean clearWhatsappAccessToken, @Size(max = 64) String whatsappPhoneNumberId,
                                       @Size(max = 120) String whatsappTemplateName,
                                       @NotBlank @Pattern(regexp = "^[a-z]{2}(_[A-Z]{2})?$") String whatsappTemplateLanguage,
                                       @NotBlank @Pattern(regexp = "^[0-9]{1,4}$") String defaultCountryCode,
                                       @NotNull Boolean ordersPush, @NotNull Boolean reservationsPush, @NotNull Boolean reservationMessages,
                                       @NotNull Boolean paymentsPush, @NotNull Boolean inventoryAlerts, @NotNull Boolean hrPush,
                                       @NotNull Boolean payrollPush, Long version) {
    }

    @Transactional(readOnly = true)
    public NotificationsView notifications(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.NOTIFICATIONS);
        return notificationsView();
    }

    private NotificationsView notificationsView() {
        var found = notificationRepo.findById(1);
        NotificationSettingsEntity e = found.orElseGet(NotificationSettingsEntity::new);
        return new NotificationsView(e.getPushProvider(), e.getExpoAccessToken() != null, e.getSmsProvider(), e.getSmsSenderId(),
                e.getHubtelClientId(), e.getHubtelClientSecret() != null, e.getArkeselApiKey() != null, e.getWhatsappProvider(),
                e.getWhatsappAccessToken() != null, e.getWhatsappPhoneNumberId(), e.getWhatsappTemplateName(),
                e.getWhatsappTemplateLanguage(), e.getDefaultCountryCode(), e.isOrdersPush(), e.isReservationsPush(),
                e.isReservationMessages(), e.isPaymentsPush(), e.isInventoryAlerts(), e.isHrPush(), e.isPayrollPush(),
                meta(e, found.isPresent()));
    }

    @Transactional
    public NotificationsView updateNotifications(UserPrincipal principal, NotificationsRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.NOTIFICATIONS);
        var found = notificationRepo.findById(1);
        NotificationSettingsEntity e = found.orElseGet(NotificationSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        Map<String, Object> before = snapshot(notificationsView());
        List<String> secrets = new ArrayList<>();
        if (applySecret(r.expoAccessToken(), r.clearExpoAccessToken(), e::setExpoAccessToken)) secrets.add("expoAccessToken");
        if (applySecret(r.hubtelClientSecret(), r.clearHubtelClientSecret(), e::setHubtelClientSecret)) secrets.add("hubtelClientSecret");
        if (applySecret(r.arkeselApiKey(), r.clearArkeselApiKey(), e::setArkeselApiKey)) secrets.add("arkeselApiKey");
        if (applySecret(r.whatsappAccessToken(), r.clearWhatsappAccessToken(), e::setWhatsappAccessToken)) secrets.add("whatsappAccessToken");
        if ("HUBTEL".equals(r.smsProvider()) && (trim(r.hubtelClientId()) == null || e.getHubtelClientSecret() == null)) {
            throw new ApiException(400, "Hubtel needs a client ID and client secret");
        }
        if ("ARKESEL".equals(r.smsProvider()) && e.getArkeselApiKey() == null) throw new ApiException(400, "Arkesel needs an API key");
        if ("META".equals(r.whatsappProvider()) && (e.getWhatsappAccessToken() == null || trim(r.whatsappPhoneNumberId()) == null)) {
            throw new ApiException(400, "WhatsApp Cloud API needs an access token and a phone number ID");
        }
        e.setPushProvider(r.pushProvider());
        e.setSmsProvider(r.smsProvider());
        e.setSmsSenderId(r.smsSenderId().trim());
        e.setHubtelClientId(trim(r.hubtelClientId()));
        e.setWhatsappProvider(r.whatsappProvider());
        e.setWhatsappPhoneNumberId(trim(r.whatsappPhoneNumberId()));
        e.setWhatsappTemplateName(trim(r.whatsappTemplateName()));
        e.setWhatsappTemplateLanguage(r.whatsappTemplateLanguage());
        e.setDefaultCountryCode(r.defaultCountryCode());
        e.setOrdersPush(r.ordersPush());
        e.setReservationsPush(r.reservationsPush());
        e.setReservationMessages(r.reservationMessages());
        e.setPaymentsPush(r.paymentsPush());
        e.setInventoryAlerts(r.inventoryAlerts());
        e.setHrPush(r.hrPush());
        e.setPayrollPush(r.payrollPush());
        e.setUpdatedBy(a.userId());
        notificationRepo.saveAndFlush(e);
        settings.evict();
        NotificationsView after = notificationsView();
        logChange(a, SettingsSection.NOTIFICATIONS, null, before, snapshot(after), secrets);
        return after;
    }

    // ================================================================== payroll

    public record PayrollView(String disbursementProvider, int payoutCheckAfterMinutes, boolean notifyPayslips, boolean paystackReady, Meta meta) {
    }

    public record PayrollRequest(@NotNull @Pattern(regexp = "NONE|PAYSTACK") String disbursementProvider,
                                 @NotNull @Min(1) @Max(1440) Integer payoutCheckAfterMinutes, @NotNull Boolean notifyPayslips, Long version) {
    }

    @Transactional(readOnly = true)
    public PayrollView payroll(UserPrincipal principal) {
        accessService.access(principal).requireView(SettingsSection.PAYROLL);
        return payrollView();
    }

    private PayrollView payrollView() {
        var found = payrollRepo.findById(1);
        PayrollSettingsEntity e = found.orElseGet(PayrollSettingsEntity::new);
        String key = settings.payments().paystackSecretKey();
        return new PayrollView(e.getDisbursementProvider(), e.getPayoutCheckAfterMinutes(), e.isNotifyPayslips(),
                key != null && key.startsWith("sk_"), meta(e, found.isPresent()));
    }

    @Transactional
    public PayrollView updatePayroll(UserPrincipal principal, PayrollRequest r) {
        SettingsAccessService.Access a = accessService.access(principal);
        a.requireManage(SettingsSection.PAYROLL);
        var found = payrollRepo.findById(1);
        PayrollSettingsEntity e = found.orElseGet(PayrollSettingsEntity::new);
        checkVersion(e, found.isPresent(), r.version());
        if ("PAYSTACK".equals(r.disbursementProvider())) {
            String key = settings.payments().paystackSecretKey();
            if (key == null || !key.startsWith("sk_")) {
                throw new ApiException(400, "Add the Paystack secret key in Settings > Payments first; payroll transfers use the same account");
            }
        }
        Map<String, Object> before = snapshot(payrollView());
        e.setDisbursementProvider(r.disbursementProvider());
        e.setPayoutCheckAfterMinutes(r.payoutCheckAfterMinutes());
        e.setNotifyPayslips(r.notifyPayslips());
        e.setUpdatedBy(a.userId());
        payrollRepo.saveAndFlush(e);
        settings.evict();
        PayrollView after = payrollView();
        logChange(a, SettingsSection.PAYROLL, null, before, snapshot(after), List.of());
        return after;
    }

    // ================================================================== helpers

    private String branchName(UUID branchId) {
        return branches.findById(branchId).map(BranchEntity::getName).orElseThrow(() -> new ApiException(404, "Branch not found"));
    }

    private static void requireAll(String what, Object... values) {
        for (Object v : values) {
            if (v == null) throw new ApiException(400, "Every value is required for the " + what);
        }
    }

    /** null: keep; blank: keep; text: replace; clear flag: remove. Returns whether the stored secret changed. */
    private static boolean applySecret(String value, Boolean clear, java.util.function.Consumer<String> setter) {
        if (Boolean.TRUE.equals(clear)) {
            setter.accept(null);
            return true;
        }
        if (value != null && !value.isBlank()) {
            setter.accept(value.trim());
            return true;
        }
        return false;
    }

    private static String trim(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> snapshot(Object view) {
        Map<String, Object> map = mapper.convertValue(view, LinkedHashMap.class);
        map.remove("meta");
        return map;
    }

    private void logChange(SettingsAccessService.Access a, SettingsSection section, UUID branchId, Map<String, Object> before,
                           Map<String, Object> after, List<String> secretsChanged) {
        Map<String, Object> changes = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            Object old = before.get(entry.getKey());
            if (!Objects.equals(old, entry.getValue()) && !entry.getKey().endsWith("Set")) {
                changes.put(entry.getKey(), Map.of("from", String.valueOf(old), "to", String.valueOf(entry.getValue())));
            }
        }
        for (String s : secretsChanged) changes.put(s, "changed");
        if (changes.isEmpty()) return;
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("changes", changes);
        logRaw(a, section, branchId, meta);
    }

    private void logRaw(SettingsAccessService.Access a, SettingsSection section, UUID branchId, Map<String, Object> details) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("section", section.key());
        if (branchId != null) meta.put("branchId", branchId.toString());
        meta.putAll(details);
        try {
            audit.log(users.findById(a.userId()).orElse(null), AuditAction.SETTINGS_CHANGED, "settings." + section.key(), branchId,
                    mapper.writeValueAsString(meta), null);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
