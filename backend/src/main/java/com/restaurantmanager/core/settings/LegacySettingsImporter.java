package com.restaurantmanager.core.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.hr.attendance.AttendancePolicyEntity;
import com.restaurantmanager.core.hr.attendance.AttendancePolicyRepository;
import com.restaurantmanager.core.hr.schedule.SchedulingPolicyEntity;
import com.restaurantmanager.core.hr.schedule.SchedulingPolicyRepository;
import com.restaurantmanager.core.hr.timesheet.OvertimeRuleEntity;
import com.restaurantmanager.core.hr.timesheet.OvertimeRuleRepository;
import com.restaurantmanager.core.profile.RestaurantProfileEntity;
import com.restaurantmanager.core.profile.RestaurantProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Moves configuration from environment properties into Settings, once. Before V65 these values came from
 * application.yml / environment variables (PAYSTACK_SECRET_KEY, SMTP_HOST, LOYALTY_POINTS_PER_CEDI, ...). On the first
 * start after upgrading, each section that has no saved row is created from the values the deployment was running
 * with, so behaviour is unchanged; from then on Settings is the only source and those variables are ignored.
 * Each import is written to the audit log (names only, never secret values). Runs before the web server starts.
 */
@Component
public class LegacySettingsImporter implements SmartInitializingSingleton {
    private static final Logger log = LoggerFactory.getLogger(LegacySettingsImporter.class);

    private final Environment env;
    private final TransactionTemplate tx;
    private final SettingsService settings;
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
    private final RestaurantProfileRepository profiles;
    private final BranchRepository branches;
    private final AttendancePolicyRepository attendancePolicies;
    private final SchedulingPolicyRepository schedulingPolicies;
    private final OvertimeRuleRepository overtimeRules;
    private final AuditService audit;
    private final ObjectMapper mapper;

    public LegacySettingsImporter(Environment env, PlatformTransactionManager txManager, SettingsService settings,
                                  MailSettingsRepository mail, PaymentSettingsRepository payments, OrderSettingsRepository orders,
                                  TableSettingsRepository tables, LoyaltySettingsRepository loyalty, HrSettingsRepository hr,
                                  InventorySettingsRepository inventory, EmailSettingsRepository email,
                                  NotificationSettingsRepository notifications, PayrollSettingsRepository payroll,
                                  RestaurantProfileRepository profiles, BranchRepository branches,
                                  AttendancePolicyRepository attendancePolicies, SchedulingPolicyRepository schedulingPolicies,
                                  OvertimeRuleRepository overtimeRules, AuditService audit, ObjectMapper mapper) {
        this.env = env;
        this.tx = new TransactionTemplate(txManager);
        this.settings = settings;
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
        this.profiles = profiles;
        this.branches = branches;
        this.attendancePolicies = attendancePolicies;
        this.schedulingPolicies = schedulingPolicies;
        this.overtimeRules = overtimeRules;
        this.audit = audit;
        this.mapper = mapper;
    }

    @Override
    public void afterSingletonsInstantiated() {
        tx.executeWithoutResult(status -> importAll());
        settings.evict();
    }

    void importAll() {
        importGeneral();
        importMail();
        importPayments();
        importOrders();
        importTables();
        importLoyalty();
        importHr();
        importInventory();
        importEmail();
        importNotifications();
        importPayroll();
    }

    // ------------------------------------------------------------------ sections

    private void importGeneral() {
        String currencyOverride = value("payments.default-currency", "PAYMENTS_DEFAULT_CURRENCY", null);
        if (profiles.existsById(RestaurantProfileEntity.SINGLETON_ID)) {
            RestaurantProfileEntity p = profiles.findById(RestaurantProfileEntity.SINGLETON_ID).orElseThrow();
            if (currencyOverride != null && !currencyOverride.equalsIgnoreCase(p.getCurrency())) {
                log.warn("PAYMENTS_DEFAULT_CURRENCY ({}) differs from the restaurant profile currency ({}); the profile currency is now used "
                        + "for payments. Change it in Settings > General if needed.", currencyOverride, p.getCurrency());
            }
            return;
        }
        String name = value("app.venue-name", "VENUE_NAME", null);
        if (name == null && currencyOverride == null) return;
        RestaurantProfileEntity p = new RestaurantProfileEntity();
        p.setName(name == null ? "Restaurant" : name);
        p.setCurrency(currencyOverride == null ? "GHS" : currencyOverride.trim().toUpperCase(Locale.ROOT));
        profiles.save(p);
        record(SettingsSection.GENERAL, List.of("name", "currency"));
    }

    private void importMail() {
        if (mail.existsById(1)) return;
        MailSettingsEntity e = new MailSettingsEntity();
        String host = value("spring.mail.host", "SPRING_MAIL_HOST", value(null, "SMTP_HOST", null));
        e.setEnabled("smtp".equalsIgnoreCase(value("email.provider", "EMAIL_PROVIDER", "log")) && host != null);
        e.setHost(host);
        e.setPort(intValue("spring.mail.port", "SMTP_PORT", 587));
        e.setUsername(value("spring.mail.username", "SMTP_USERNAME", null));
        e.setPassword(value("spring.mail.password", "SMTP_PASSWORD", null));
        e.setAuth(boolValue("spring.mail.properties.mail.smtp.auth", "SMTP_AUTH", true));
        e.setSecurity(boolValue("spring.mail.properties.mail.smtp.starttls.enable", "SMTP_STARTTLS", true) ? "STARTTLS" : "NONE");
        e.setFromAddress(value("email.from", "EMAIL_FROM", "no-reply@restaurant.local"));
        mail.save(e);
        record(SettingsSection.MAIL, List.of("enabled", "host", "port", "username", "password", "auth", "security", "fromAddress"));
    }

    private void importPayments() {
        if (payments.existsById(1)) return;
        PaymentSettingsEntity e = new PaymentSettingsEntity();
        String secret = value("payments.paystack.secret-key", "PAYSTACK_SECRET_KEY", null);
        boolean live = "live".equalsIgnoreCase(value("payments.paystack.mode", "PAYSTACK_MODE", "stub"));
        e.setGateway(live && secret != null && secret.startsWith("sk_") ? "PAYSTACK" : "SIMULATED");
        e.setPaystackEnvironment(secret != null && secret.startsWith("sk_live_") ? "LIVE" : "TEST");
        e.setPaystackSecretKey(secret);
        e.setCallbackUrl(value("payments.paystack.callback-url", "PAYSTACK_CALLBACK_URL", null));
        e.setRequireOpenShiftForCash(boolValue("app.shifts.require-open-shift-for-cash", "SHIFTS_REQUIRE_OPEN_FOR_CASH", true));
        e.setPendingCheckAfterMinutes(clamp(intValue("payments.reconciliation.pending-older-than-minutes",
                "PAYMENTS_RECONCILIATION_PENDING_OLDER_THAN_MINUTES", 15), 1, 1440));
        payments.save(e);
        record(SettingsSection.PAYMENTS, List.of("gateway", "paystackEnvironment", "paystackSecretKey", "callbackUrl",
                "requireOpenShiftForCash", "pendingCheckAfterMinutes"));
    }

    private void importOrders() {
        if (orders.findFirstByBranchIdIsNull().isPresent()) return;
        OrderSettingsEntity e = new OrderSettingsEntity();
        e.setAcceptingOnlineOrders(true);
        e.setPickupEnabled(true);
        e.setDeliveryEnabled(true);
        e.setMinimumOrderAmount(BigDecimal.ZERO);
        e.setCustomerCanCancelPending(true);
        e.setUnpaidPickupExpiryMinutes(clamp(intValue("orders.unpaid-pickup.expire-after-minutes", "ORDERS_UNPAID_PICKUP_EXPIRE_AFTER_MINUTES", 30), 5, 1440));
        e.setGroupOrderIdleExpiryHours(clamp(intValue("app.group-orders.idle-expiry-hours", "GROUP_ORDER_IDLE_EXPIRY_HOURS", 24), 1, 168));
        e.setFeedbackWindowDays(clamp(intValue("app.feedback.customer-window-days", "FEEDBACK_CUSTOMER_WINDOW_DAYS", 14), 1, 90));
        String code = value("app.orders.default-branch-code", "ORDER_DEFAULT_BRANCH_CODE", null);
        if (code != null) {
            branches.findByCodeIgnoreCase(code.trim()).map(BranchEntity::getId).ifPresentOrElse(e::setDefaultBranchId,
                    () -> log.warn("ORDER_DEFAULT_BRANCH_CODE {} matches no branch; choose the default branch in Settings > Orders", code));
        }
        orders.save(e);
        record(SettingsSection.ORDERS, List.of("unpaidPickupExpiryMinutes", "groupOrderIdleExpiryHours", "feedbackWindowDays", "defaultBranchId"));
    }

    private void importTables() {
        if (tables.findFirstByBranchIdIsNull().isPresent()) return;
        TableSettingsEntity e = new TableSettingsEntity();
        e.setQrOrderingEnabled(true);
        e.setOnlineReservationsEnabled(true);
        e.setReservationHoldBeforeMinutes(clamp(intValue("app.reservations.hold-before-minutes", "RESERVATION_HOLD_BEFORE_MINUTES", 60), 0, 720));
        e.setReservationNoShowAfterMinutes(clamp(intValue("app.reservations.no-show-after-minutes", "RESERVATION_NO_SHOW_AFTER_MINUTES", 30), 5, 720));
        e.setServedUnpaidAlertMinutes(clamp(intValue("tables.payment-watch.served-unpaid-minutes", "TABLES_SERVED_UNPAID_MINUTES", 20), 1, 600));
        e.setBillWaitingAlertMinutes(clamp(intValue("tables.payment-watch.bill-waiting-minutes", "TABLES_BILL_WAITING_MINUTES", 10), 1, 600));
        tables.save(e);
        record(SettingsSection.TABLES, List.of("reservationHoldBeforeMinutes", "reservationNoShowAfterMinutes", "servedUnpaidAlertMinutes",
                "billWaitingAlertMinutes"));
    }

    private void importLoyalty() {
        if (loyalty.existsById(1)) return;
        LoyaltySettingsEntity e = new LoyaltySettingsEntity();
        e.setEnabled(boolValue("loyalty.auto-accrue", "LOYALTY_AUTO_ACCRUE", true));
        e.setPointsPerUnit(clamp(intValue("loyalty.points-per-cedi", "LOYALTY_POINTS_PER_CEDI", 1), 0, 1000));
        String pointValue = value("loyalty.point-value", "LOYALTY_POINT_VALUE", "0.01");
        e.setPointValue(new BigDecimal(pointValue.trim()).setScale(4, java.math.RoundingMode.HALF_UP));
        e.setMaxRedeemPercent(clamp(intValue("loyalty.max-redeem-percent", "LOYALTY_MAX_REDEEM_PERCENT", 50), 0, 100));
        loyalty.save(e);
        record(SettingsSection.LOYALTY, List.of("enabled", "pointsPerUnit", "pointValue", "maxRedeemPercent"));
    }

    private void importHr() {
        if (!hr.existsById(1)) {
            HrSettingsEntity e = new HrSettingsEntity();
            e.setClockPinMaxAttempts(clamp(intValue("hr.attendance.pin-max-attempts", "HR_CLOCK_PIN_MAX_ATTEMPTS", 5), 3, 20));
            e.setClockPinLockoutMinutes(clamp(intValue("hr.attendance.pin-lockout-minutes", "HR_CLOCK_PIN_LOCKOUT_MINUTES", 15), 1, 1440));
            String days = value("hr.leave.non-working-days", "HR_LEAVE_NON_WORKING_DAYS", "SAT,SUN");
            e.setLeaveNonWorkingDays(String.join(",", SettingsService.days(days).stream().sorted()
                    .map(d -> d.name().substring(0, 3)).toList()));
            hr.save(e);
            record(SettingsSection.HR, List.of("clockPinMaxAttempts", "clockPinLockoutMinutes", "leaveNonWorkingDays"));
        }
        // The attendance, scheduling and overtime fallbacks were configurable; if a deployment set any of them and has
        // not saved an organisation policy, save one with those values so nothing changes.
        if (attendancePolicies.findFirstByBranchIdIsNull().isEmpty() && anySet(List.of("HR_DEFAULT_LATE_GRACE_MINUTES",
                "HR_DEFAULT_EARLY_LEAVE_GRACE_MINUTES", "HR_DEFAULT_EARLY_CLOCK_IN_MINUTES", "HR_DEFAULT_UNSCHEDULED_CLOCK_IN",
                "HR_DEFAULT_REQUIRE_CORRECTION_APPROVAL", "HR_DEFAULT_MEAL_BREAK_PAID", "HR_DEFAULT_REST_BREAK_PAID",
                "HR_DEFAULT_ALLOW_SELF_CLOCK", "HR_DEFAULT_MISSED_CLOCK_OUT_MINUTES"), "hr.attendance.default-")) {
            AttendancePolicyEntity p = new AttendancePolicyEntity();
            p.setLateGraceMinutes(intValue("hr.attendance.default-late-grace-minutes", "HR_DEFAULT_LATE_GRACE_MINUTES", 5));
            p.setEarlyLeaveGraceMinutes(intValue("hr.attendance.default-early-leave-grace-minutes", "HR_DEFAULT_EARLY_LEAVE_GRACE_MINUTES", 5));
            p.setEarlyClockInMinutes(intValue("hr.attendance.default-early-clock-in-minutes", "HR_DEFAULT_EARLY_CLOCK_IN_MINUTES", 30));
            p.setUnscheduledClockIn(value("hr.attendance.default-unscheduled-clock-in", "HR_DEFAULT_UNSCHEDULED_CLOCK_IN", "ALLOW").toUpperCase(Locale.ROOT));
            p.setRequireCorrectionApproval(boolValue("hr.attendance.default-require-correction-approval", "HR_DEFAULT_REQUIRE_CORRECTION_APPROVAL", true));
            p.setMealBreakPaid(boolValue("hr.attendance.default-meal-break-paid", "HR_DEFAULT_MEAL_BREAK_PAID", false));
            p.setRestBreakPaid(boolValue("hr.attendance.default-rest-break-paid", "HR_DEFAULT_REST_BREAK_PAID", true));
            p.setAllowSelfClock(boolValue("hr.attendance.default-allow-self-clock", "HR_DEFAULT_ALLOW_SELF_CLOCK", true));
            p.setMissedClockOutMinutes(intValue("hr.attendance.default-missed-clock-out-minutes", "HR_DEFAULT_MISSED_CLOCK_OUT_MINUTES", 120));
            attendancePolicies.save(p);
            record(SettingsSection.HR, List.of("attendancePolicy"));
        }
        if (schedulingPolicies.findFirstByBranchIdIsNull().isEmpty() && anySet(List.of("HR_DEFAULT_MIN_REST_MINUTES",
                "HR_DEFAULT_MAX_SHIFT_MINUTES", "HR_DEFAULT_MAX_WEEKLY_MINUTES"), "hr.scheduling.default-")) {
            SchedulingPolicyEntity p = new SchedulingPolicyEntity();
            p.setMinRestMinutes(intValue("hr.scheduling.default-min-rest-minutes", "HR_DEFAULT_MIN_REST_MINUTES", 480));
            p.setMaxShiftMinutes(intValue("hr.scheduling.default-max-shift-minutes", "HR_DEFAULT_MAX_SHIFT_MINUTES", 720));
            p.setMaxWeeklyMinutes(intValue("hr.scheduling.default-max-weekly-minutes", "HR_DEFAULT_MAX_WEEKLY_MINUTES", 2880));
            schedulingPolicies.save(p);
            record(SettingsSection.HR, List.of("schedulingPolicy"));
        }
        if (overtimeRules.findByBranchIdIsNullOrderByEffectiveFromDesc().isEmpty() && anySet(List.of("HR_DEFAULT_OT_DAILY_THRESHOLD_MINUTES",
                "HR_DEFAULT_OT_WEEKLY_THRESHOLD_MINUTES", "HR_DEFAULT_OT_DAILY_MULTIPLIER", "HR_DEFAULT_OT_WEEKLY_MULTIPLIER",
                "HR_DEFAULT_OT_HOLIDAY_MULTIPLIER", "HR_DEFAULT_OT_REQUIRES_APPROVAL"), "hr.overtime.default-")) {
            OvertimeRuleEntity r = new OvertimeRuleEntity();
            r.setEffectiveFrom(LocalDate.of(2000, 1, 1));
            r.setDailyThresholdMinutes(intValue("hr.overtime.default-daily-threshold-minutes", "HR_DEFAULT_OT_DAILY_THRESHOLD_MINUTES", 480));
            r.setWeeklyThresholdMinutes(intValue("hr.overtime.default-weekly-threshold-minutes", "HR_DEFAULT_OT_WEEKLY_THRESHOLD_MINUTES", 2880));
            r.setDailyMultiplier(new BigDecimal(value("hr.overtime.default-daily-multiplier", "HR_DEFAULT_OT_DAILY_MULTIPLIER", "1.5")));
            r.setWeeklyMultiplier(new BigDecimal(value("hr.overtime.default-weekly-multiplier", "HR_DEFAULT_OT_WEEKLY_MULTIPLIER", "1.5")));
            r.setHolidayMultiplier(new BigDecimal(value("hr.overtime.default-holiday-multiplier", "HR_DEFAULT_OT_HOLIDAY_MULTIPLIER", "2.0")));
            r.setRequiresApproval(boolValue("hr.overtime.default-requires-approval", "HR_DEFAULT_OT_REQUIRES_APPROVAL", true));
            r.setNote("Imported from the environment settings this deployment used before Settings");
            overtimeRules.save(r);
            record(SettingsSection.HR, List.of("overtimeRule"));
        }
    }

    private void importInventory() {
        if (inventory.existsById(1)) return;
        InventorySettingsEntity e = new InventorySettingsEntity();
        e.setBlockWhenInsufficient(boolValue("inventory.block-when-insufficient", "INVENTORY_BLOCK_WHEN_INSUFFICIENT", true));
        inventory.save(e);
        record(SettingsSection.INVENTORY, List.of("blockWhenInsufficient"));
    }

    private void importEmail() {
        if (email.existsById(1)) return;
        email.save(new EmailSettingsEntity());
        record(SettingsSection.EMAIL, List.of("enabled"));
    }

    private void importNotifications() {
        if (notifications.existsById(1)) return;
        NotificationSettingsEntity e = new NotificationSettingsEntity();
        String expoToken = value("app.push.expo-access-token", "EXPO_ACCESS_TOKEN", null);
        e.setPushProvider("expo".equalsIgnoreCase(value("app.push.provider", "PUSH_PROVIDER", "log")) ? "EXPO" : "LOG");
        e.setExpoAccessToken(expoToken);
        String sms = value("notifications.sms.provider", "SMS_PROVIDER", "log").toUpperCase(Locale.ROOT);
        e.setHubtelClientId(value("notifications.sms.hubtel-client-id", "HUBTEL_CLIENT_ID", null));
        e.setHubtelClientSecret(value("notifications.sms.hubtel-client-secret", "HUBTEL_CLIENT_SECRET", null));
        e.setArkeselApiKey(value("notifications.sms.arkesel-api-key", "ARKESEL_API_KEY", null));
        boolean smsOk = switch (sms) {
            case "HUBTEL" -> e.getHubtelClientId() != null && e.getHubtelClientSecret() != null;
            case "ARKESEL" -> e.getArkeselApiKey() != null;
            default -> false;
        };
        if (!smsOk && !"LOG".equals(sms)) log.warn("SMS_PROVIDER={} is missing its credentials; SMS stays off (log only) until set in Settings > Notifications", sms);
        e.setSmsProvider(smsOk ? sms : "LOG");
        String sender = value("notifications.sms.sender-id", "SMS_SENDER_ID", "RestoMgr").replaceAll("[^A-Za-z0-9 ]", "");
        e.setSmsSenderId(sender.isBlank() ? "RestoMgr" : sender.substring(0, Math.min(11, sender.length())));
        e.setWhatsappAccessToken(value("notifications.whatsapp.access-token", "WHATSAPP_ACCESS_TOKEN", null));
        e.setWhatsappPhoneNumberId(value("notifications.whatsapp.phone-number-id", "WHATSAPP_PHONE_NUMBER_ID", null));
        e.setWhatsappTemplateName(value("notifications.whatsapp.template-name", "WHATSAPP_TEMPLATE_NAME", null));
        e.setWhatsappTemplateLanguage(value("notifications.whatsapp.template-language", "WHATSAPP_TEMPLATE_LANGUAGE", "en"));
        boolean meta = "meta".equalsIgnoreCase(value("notifications.whatsapp.provider", "WHATSAPP_PROVIDER", "log"));
        e.setWhatsappProvider(meta && e.getWhatsappAccessToken() != null && e.getWhatsappPhoneNumberId() != null ? "META" : "LOG");
        e.setDefaultCountryCode(value("notifications.default-country-code", "NOTIFICATIONS_DEFAULT_COUNTRY_CODE", "233").replaceAll("[^0-9]", ""));
        notifications.save(e);
        record(SettingsSection.NOTIFICATIONS, List.of("pushProvider", "expoAccessToken", "smsProvider", "smsSenderId", "hubtelClientId",
                "hubtelClientSecret", "arkeselApiKey", "whatsappProvider", "whatsappAccessToken", "whatsappPhoneNumberId",
                "whatsappTemplateName", "whatsappTemplateLanguage", "defaultCountryCode"));
    }

    private void importPayroll() {
        if (payroll.existsById(1)) return;
        PayrollSettingsEntity e = new PayrollSettingsEntity();
        String provider = value("payroll.disbursement.provider", "PAYROLL_DISBURSEMENT_PROVIDER", "none");
        e.setDisbursementProvider("paystack".equalsIgnoreCase(provider) ? "PAYSTACK" : "NONE");
        e.setPayoutCheckAfterMinutes(clamp(intValue("payroll.disbursement.reconcile-after-minutes", "PAYROLL_PAYOUT_RECONCILE_AFTER_MINUTES", 5), 1, 1440));
        payroll.save(e);
        record(SettingsSection.PAYROLL, List.of("disbursementProvider", "payoutCheckAfterMinutes"));
    }

    // ------------------------------------------------------------------ reading the old configuration

    /** The old property key (application properties, -D, relaxed env binding), else the documented environment variable. */
    private String value(String property, String envVar, String fallback) {
        String v = property == null ? null : env.getProperty(property);
        if ((v == null || v.isBlank()) && envVar != null) v = env.getProperty(envVar);
        return v == null || v.isBlank() ? fallback : v.trim();
    }

    private int intValue(String property, String envVar, int fallback) {
        String v = value(property, envVar, null);
        try {
            return v == null ? fallback : Integer.parseInt(v);
        } catch (NumberFormatException ex) {
            log.warn("Ignoring {}={}: not a whole number", envVar, v);
            return fallback;
        }
    }

    private boolean boolValue(String property, String envVar, boolean fallback) {
        String v = value(property, envVar, null);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }

    private boolean anySet(List<String> envVars, String propertyPrefix) {
        for (String name : envVars) {
            if (env.getProperty(name) != null) return true;
            String property = propertyPrefix + name.replaceFirst("^HR_DEFAULT_(OT_)?", "").toLowerCase(Locale.ROOT).replace('_', '-');
            if (env.getProperty(property) != null) return true;
        }
        return false;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private void record(SettingsSection section, List<String> fields) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("section", section.key());
        meta.put("source", "environment");
        meta.put("fields", new ArrayList<>(fields));
        try {
            audit.log(null, AuditAction.SETTINGS_IMPORTED, "settings." + section.key(), null, mapper.writeValueAsString(meta), null);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
        log.info("Settings > {}: created from the environment configuration", section.label());
    }
}
