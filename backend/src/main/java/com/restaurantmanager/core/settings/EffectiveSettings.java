package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.order.OrderType;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The values modules act on: immutable snapshots read through {@link SettingsService}. Secrets are decrypted here only. */
public final class EffectiveSettings {
    private EffectiveSettings() {
    }

    public record Mail(boolean enabled, String host, int port, String username, String password, boolean auth, String security,
                       String fromAddress, String fromName, String replyTo, long version) {
        /** SMTP is switched on and has a host: email is delivered rather than logged. */
        public boolean usable() {
            return enabled && host != null && !host.isBlank();
        }
    }

    public record Payments(String gateway, String paystackEnvironment, String paystackPublicKey, String paystackSecretKey,
                           String callbackUrl, boolean cashEnabled, boolean mobileMoneyEnabled, boolean cardEnabled,
                           List<String> onlineChannels, boolean requireOpenShiftForCash, int pendingCheckAfterMinutes, long version) {
        public boolean paystack() {
            return "PAYSTACK".equals(gateway);
        }
    }

    public record Orders(boolean acceptingOnlineOrders, String pausedMessage, boolean pickupEnabled, boolean deliveryEnabled,
                         BigDecimal minimumOrderAmount, boolean customerCanCancelPending, int unpaidPickupExpiryMinutes,
                         int groupOrderIdleExpiryHours, int feedbackWindowDays, UUID defaultBranchId) {
    }

    public record Tables(boolean qrOrderingEnabled, boolean onlineReservationsEnabled, int reservationHoldBeforeMinutes,
                         int reservationNoShowAfterMinutes, int servedUnpaidAlertMinutes, int billWaitingAlertMinutes) {
    }

    public record Loyalty(boolean enabled, int pointsPerUnit, BigDecimal pointValue, int minRedeemPoints, int maxRedeemPercent,
                          Set<OrderType> eligibleOrderTypes, boolean notifyOnEarn) {
    }

    public record Hr(int clockPinMaxAttempts, int clockPinLockoutMinutes, Set<DayOfWeek> leaveNonWorkingDays) {
    }

    public record Inventory(boolean blockWhenInsufficient) {
    }

    public record Email(boolean enabled, String staffCopyAddress) {
    }

    public record Notifications(String pushProvider, String expoAccessToken, String smsProvider, String smsSenderId,
                                String hubtelClientId, String hubtelClientSecret, String arkeselApiKey, String whatsappProvider,
                                String whatsappAccessToken, String whatsappPhoneNumberId, String whatsappTemplateName,
                                String whatsappTemplateLanguage, String defaultCountryCode, boolean ordersPush,
                                boolean reservationsPush, boolean reservationMessages, boolean paymentsPush, boolean inventoryAlerts,
                                boolean hrPush, boolean payrollPush, long version) {
        public boolean push(NotificationCategory category) {
            return switch (category) {
                case ORDERS -> ordersPush;
                case RESERVATIONS -> reservationsPush;
                case PAYMENTS -> paymentsPush;
                case INVENTORY -> inventoryAlerts;
                case HR -> hrPush;
                case PAYROLL -> payrollPush;
                case ALWAYS -> true;
            };
        }
    }

    public record Payroll(String disbursementProvider, int payoutCheckAfterMinutes, boolean notifyPayslips) {
    }
}
