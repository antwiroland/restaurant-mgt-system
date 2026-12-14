package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.order.OrderType;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The single place modules read their configuration from. Values come from the settings tables (edited in Settings),
 * so a change applies without a restart: this instance sees it immediately (the cache is cleared on save) and other
 * instances within {@link #TTL_MILLIS}. Before anything was saved or imported, the built-in defaults apply.
 */
@Service
public class SettingsService {
    static final long TTL_MILLIS = 30_000;

    /** Organisation defaults for orders when no row exists yet. */
    static final EffectiveSettings.Orders DEFAULT_ORDERS = new EffectiveSettings.Orders(true, null, true, true, BigDecimal.ZERO,
            true, 30, 24, 14, null);
    static final EffectiveSettings.Tables DEFAULT_TABLES = new EffectiveSettings.Tables(true, true, 60, 30, 20, 10);

    private final MailSettingsRepository mail;
    private final PaymentSettingsRepository payments;
    private final OrderSettingsRepository orders;
    private final TableSettingsRepository tables;
    private final LoyaltySettingsRepository loyalty;
    private final HrSettingsRepository hr;
    private final InventorySettingsRepository inventory;
    private final EmailSettingsRepository email;
    private final NotificationSettingsRepository notifications;
    private final PayrollSettingsRepository payroll;

    private record Cached(Object value, long loadedAt) {
    }

    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public SettingsService(MailSettingsRepository mail, PaymentSettingsRepository payments, OrderSettingsRepository orders,
                           TableSettingsRepository tables, LoyaltySettingsRepository loyalty, HrSettingsRepository hr,
                           InventorySettingsRepository inventory, EmailSettingsRepository email,
                           NotificationSettingsRepository notifications, PayrollSettingsRepository payroll) {
        this.mail = mail;
        this.payments = payments;
        this.orders = orders;
        this.tables = tables;
        this.loyalty = loyalty;
        this.hr = hr;
        this.inventory = inventory;
        this.email = email;
        this.notifications = notifications;
        this.payroll = payroll;
    }

    /** Called after any settings change, so this instance reads the new values at once. */
    public void evict() {
        cache.clear();
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Supplier<T> loader) {
        long now = System.currentTimeMillis();
        Cached hit = cache.get(key);
        if (hit != null && now - hit.loadedAt() < TTL_MILLIS) return (T) hit.value();
        T value = loader.get();
        cache.put(key, new Cached(value, now));
        return value;
    }

    public EffectiveSettings.Mail mail() {
        return cached("mail", () -> {
            MailSettingsEntity e = mail.findById(1).orElseGet(MailSettingsEntity::new);
            return new EffectiveSettings.Mail(e.isEnabled(), blank(e.getHost()), e.getPort(), blank(e.getUsername()), e.getPassword(),
                    e.isAuth(), e.getSecurity(), e.getFromAddress() == null ? "no-reply@restaurant.local" : e.getFromAddress(),
                    blank(e.getFromName()), blank(e.getReplyTo()), e.getVersion());
        });
    }

    public EffectiveSettings.Payments payments() {
        return cached("payments", () -> {
            PaymentSettingsEntity e = payments.findById(1).orElseGet(PaymentSettingsEntity::new);
            return new EffectiveSettings.Payments(e.getGateway(), e.getPaystackEnvironment(), blank(e.getPaystackPublicKey()),
                    blank(e.getPaystackSecretKey()), blank(e.getCallbackUrl()), e.isCashEnabled(), e.isMobileMoneyEnabled(),
                    e.isCardEnabled(), csv(e.getOnlineChannels()), e.isRequireOpenShiftForCash(), e.getPendingCheckAfterMinutes(),
                    e.getVersion());
        });
    }

    /** Organisation values, overridden field by field by the branch's row when it has one. */
    public EffectiveSettings.Orders orders(UUID branchId) {
        return cached("orders:" + branchId, () -> {
            EffectiveSettings.Orders org = orders.findFirstByBranchIdIsNull().map(SettingsService::ordersOf).orElse(DEFAULT_ORDERS);
            if (branchId == null) return org;
            return orders.findByBranchId(branchId).map(b -> mergeOrders(org, b)).orElse(org);
        });
    }

    public EffectiveSettings.Tables tables(UUID branchId) {
        return cached("tables:" + branchId, () -> {
            EffectiveSettings.Tables org = tables.findFirstByBranchIdIsNull().map(SettingsService::tablesOf).orElse(DEFAULT_TABLES);
            if (branchId == null) return org;
            return tables.findByBranchId(branchId).map(b -> mergeTables(org, b)).orElse(org);
        });
    }

    /** The organisation's table settings and every branch's effective ones, for jobs that scan all branches. */
    public java.util.List<EffectiveSettings.Tables> allTables() {
        return cached("tables:all", () -> {
            java.util.List<EffectiveSettings.Tables> all = new java.util.ArrayList<>();
            EffectiveSettings.Tables org = tables(null);
            all.add(org);
            tables.findByBranchIdIsNotNull().forEach(b -> all.add(mergeTables(org, b)));
            return java.util.List.copyOf(all);
        });
    }

    public EffectiveSettings.Loyalty loyalty() {
        return cached("loyalty", () -> {
            LoyaltySettingsEntity e = loyalty.findById(1).orElseGet(LoyaltySettingsEntity::new);
            Set<OrderType> types = EnumSet.noneOf(OrderType.class);
            for (String t : csv(e.getEligibleOrderTypes())) types.add(OrderType.valueOf(t));
            return new EffectiveSettings.Loyalty(e.isEnabled(), e.getPointsPerUnit(), e.getPointValue(), e.getMinRedeemPoints(),
                    e.getMaxRedeemPercent(), types, e.isNotifyOnEarn());
        });
    }

    public EffectiveSettings.Hr hr() {
        return cached("hr", () -> {
            HrSettingsEntity e = hr.findById(1).orElseGet(HrSettingsEntity::new);
            return new EffectiveSettings.Hr(e.getClockPinMaxAttempts(), e.getClockPinLockoutMinutes(), days(e.getLeaveNonWorkingDays()));
        });
    }

    public EffectiveSettings.Inventory inventory() {
        return cached("inventory", () -> new EffectiveSettings.Inventory(
                inventory.findById(1).orElseGet(InventorySettingsEntity::new).isBlockWhenInsufficient()));
    }

    public EffectiveSettings.Email email() {
        return cached("email", () -> {
            EmailSettingsEntity e = email.findById(1).orElseGet(EmailSettingsEntity::new);
            return new EffectiveSettings.Email(e.isEnabled(), blank(e.getStaffCopyAddress()));
        });
    }

    public EffectiveSettings.Notifications notifications() {
        return cached("notifications", () -> {
            NotificationSettingsEntity e = notifications.findById(1).orElseGet(NotificationSettingsEntity::new);
            return new EffectiveSettings.Notifications(e.getPushProvider(), blank(e.getExpoAccessToken()), e.getSmsProvider(),
                    e.getSmsSenderId(), blank(e.getHubtelClientId()), blank(e.getHubtelClientSecret()), blank(e.getArkeselApiKey()),
                    e.getWhatsappProvider(), blank(e.getWhatsappAccessToken()), blank(e.getWhatsappPhoneNumberId()),
                    blank(e.getWhatsappTemplateName()), e.getWhatsappTemplateLanguage(), e.getDefaultCountryCode(),
                    e.isOrdersPush(), e.isReservationsPush(), e.isReservationMessages(), e.isPaymentsPush(), e.isInventoryAlerts(),
                    e.isHrPush(), e.isPayrollPush(), e.getVersion());
        });
    }

    public EffectiveSettings.Payroll payroll() {
        return cached("payroll", () -> {
            PayrollSettingsEntity e = payroll.findById(1).orElseGet(PayrollSettingsEntity::new);
            return new EffectiveSettings.Payroll(e.getDisbursementProvider(), e.getPayoutCheckAfterMinutes(), e.isNotifyPayslips());
        });
    }

    // ------------------------------------------------------------------ helpers

    static EffectiveSettings.Orders ordersOf(OrderSettingsEntity e) {
        return mergeOrders(DEFAULT_ORDERS, e);
    }

    static EffectiveSettings.Orders mergeOrders(EffectiveSettings.Orders base, OrderSettingsEntity o) {
        return new EffectiveSettings.Orders(
                pick(o.getAcceptingOnlineOrders(), base.acceptingOnlineOrders()),
                o.getPausedMessage() != null ? o.getPausedMessage() : base.pausedMessage(),
                pick(o.getPickupEnabled(), base.pickupEnabled()),
                pick(o.getDeliveryEnabled(), base.deliveryEnabled()),
                pick(o.getMinimumOrderAmount(), base.minimumOrderAmount()),
                pick(o.getCustomerCanCancelPending(), base.customerCanCancelPending()),
                pick(o.getUnpaidPickupExpiryMinutes(), base.unpaidPickupExpiryMinutes()),
                pick(o.getGroupOrderIdleExpiryHours(), base.groupOrderIdleExpiryHours()),
                pick(o.getFeedbackWindowDays(), base.feedbackWindowDays()),
                o.getBranchId() == null ? o.getDefaultBranchId() : base.defaultBranchId());
    }

    static EffectiveSettings.Tables tablesOf(TableSettingsEntity e) {
        return mergeTables(DEFAULT_TABLES, e);
    }

    static EffectiveSettings.Tables mergeTables(EffectiveSettings.Tables base, TableSettingsEntity t) {
        return new EffectiveSettings.Tables(
                pick(t.getQrOrderingEnabled(), base.qrOrderingEnabled()),
                pick(t.getOnlineReservationsEnabled(), base.onlineReservationsEnabled()),
                pick(t.getReservationHoldBeforeMinutes(), base.reservationHoldBeforeMinutes()),
                pick(t.getReservationNoShowAfterMinutes(), base.reservationNoShowAfterMinutes()),
                pick(t.getServedUnpaidAlertMinutes(), base.servedUnpaidAlertMinutes()),
                pick(t.getBillWaitingAlertMinutes(), base.billWaitingAlertMinutes()));
    }

    private static <T> T pick(T value, T fallback) {
        return value != null ? value : fallback;
    }

    static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    static List<String> csv(String v) {
        if (v == null || v.isBlank()) return List.of();
        return Arrays.stream(v.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    static Set<DayOfWeek> days(String v) {
        Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        for (String d : csv(v)) {
            String key = d.toUpperCase(Locale.ROOT);
            for (DayOfWeek day : DayOfWeek.values()) {
                if (day.name().startsWith(key)) out.add(day);
            }
        }
        return out;
    }
}
