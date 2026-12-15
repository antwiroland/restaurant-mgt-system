package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.notification.email.EmailGateway;
import com.restaurantmanager.core.notification.sms.SmsGateway;
import com.restaurantmanager.core.notification.whatsapp.WhatsAppService;
import com.restaurantmanager.core.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Reservation messages to the guest over every channel we have: SMS and WhatsApp (Settings > Notifications) and
 * email (when the guest has an account with an email; Settings > Email templates for booked, confirmed and
 * cancelled). Messages carrying the guest's reservation code always go by SMS, since the guest needs the code to
 * manage the booking; the other SMS/WhatsApp messages follow the "reservation messages" switch. Messages go out only
 * after the transaction commits, so a rolled-back booking never sends a code. Delivery failures are logged, never
 * thrown: the booking stands.
 */
@Component
public class ReservationNotifier {
    private static final Logger log = LoggerFactory.getLogger(ReservationNotifier.class);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH);

    private static final java.time.format.DateTimeFormatter TIME = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
    private final SmsGateway smsGateway;
    private final WhatsAppService whatsAppService;
    private final EmailGateway emailGateway;
    private final UserRepository userRepository;
    private final com.restaurantmanager.core.profile.RestaurantProfileService profile;
    private final com.restaurantmanager.core.settings.SettingsService settings;
    private final com.restaurantmanager.core.settings.TemplatedEmailService emails;
    private final String manageUrl;
    private final ZoneId zone;

    public ReservationNotifier(SmsGateway smsGateway,
                               WhatsAppService whatsAppService,
                               EmailGateway emailGateway,
                               UserRepository userRepository,
                               com.restaurantmanager.core.profile.RestaurantProfileService profile,
                               com.restaurantmanager.core.settings.SettingsService settings,
                               com.restaurantmanager.core.settings.TemplatedEmailService emails,
                               @Value("${app.public-web-url:http://localhost:3000}") String publicWebUrl,
                               @Value("${app.timezone:Africa/Accra}") String timezone) {
        this.smsGateway = smsGateway;
        this.whatsAppService = whatsAppService;
        this.emailGateway = emailGateway;
        this.userRepository = userRepository;
        this.profile = profile;
        this.settings = settings;
        this.emails = emails;
        this.manageUrl = publicWebUrl.replaceAll("/+$", "") + "/reserve/manage";
        this.zone = ZoneId.of(timezone);
    }

    public void reservationCreated(ReservationEntity r, String code) {
        String text = "%s: table for %d on %s is booked (ref %s). Your reservation code is %s. Use it to view or cancel at %s. Keep it private."
                .formatted(profile.displayName(), r.getPartySize(), when(r), r.getReference(), code, manageUrl);
        send(r, true, text, null, null);
        email(r, com.restaurantmanager.core.settings.EmailTemplateType.RESERVATION_BOOKED, java.util.Map.of(
                "venue", profile.displayName(), "reference", r.getReference(), "partySize", String.valueOf(r.getPartySize()),
                "when", when(r), "code", code, "manageUrl", manageUrl));
    }

    public void reservationConfirmed(ReservationEntity r) {
        send(r, false, "%s: your reservation %s on %s is confirmed (table %s)."
                .formatted(profile.displayName(), r.getReference(), when(r), r.getTable().getNumber()), null, null);
        email(r, com.restaurantmanager.core.settings.EmailTemplateType.RESERVATION_CONFIRMED, java.util.Map.of(
                "venue", profile.displayName(), "reference", r.getReference(), "when", when(r), "table", r.getTable().getNumber()));
    }

    public void reservationCancelled(ReservationEntity r) {
        send(r, false, "%s: reservation %s on %s has been cancelled.".formatted(profile.displayName(), r.getReference(), when(r)),
                null, null);
        email(r, com.restaurantmanager.core.settings.EmailTemplateType.RESERVATION_CANCELLED, java.util.Map.of(
                "venue", profile.displayName(), "reference", r.getReference(), "when", when(r)));
    }

    public void codeReissued(ReservationEntity r, String code) {
        String text = "%s: your new reservation code for %s on %s is %s. Your previous code no longer works. Manage at %s."
                .formatted(profile.displayName(), r.getReference(), when(r), code, manageUrl);
        send(r, true, text, "New code for reservation " + r.getReference(), text);
    }

    /** Deposit is due to confirm the booking; the guest pays from the manage page with their code. */
    public void depositDue(ReservationEntity r, java.math.BigDecimal amount, java.time.Instant payBy) {
        String text = "%s: to confirm reservation %s on %s please pay the %s %s deposit by %s at %s."
                .formatted(profile.displayName(), r.getReference(), when(r), profile.currency(), amount.toPlainString(),
                        TIME.format(payBy.atZone(zone)), manageUrl);
        send(r, false, text, "Deposit for reservation " + r.getReference(), text);
    }

    public void depositReceived(ReservationEntity r, java.math.BigDecimal amount) {
        String text = "%s: we received your %s %s deposit for reservation %s on %s. Thank you."
                .formatted(profile.displayName(), profile.currency(), amount.toPlainString(), r.getReference(), when(r));
        send(r, false, text, "Deposit received for " + r.getReference(), text);
    }

    /** After a cancellation or no-show: what was refunded and what was kept. */
    public void depositSettled(ReservationEntity r, java.math.BigDecimal refunded, java.math.BigDecimal kept, boolean cashRefundDue) {
        StringBuilder text = new StringBuilder(profile.displayName()).append(": reservation ").append(r.getReference()).append(".");
        if (refunded.signum() > 0) {
            text.append(" ").append(profile.currency()).append(" ").append(refunded.toPlainString()).append(" of your deposit has been refunded.");
        }
        if (cashRefundDue) {
            text.append(" Your cash deposit can be collected at the restaurant.");
        }
        if (kept.signum() > 0) {
            text.append(" ").append(profile.currency()).append(" ").append(kept.toPlainString()).append(" was kept as a fee under our booking policy.");
        }
        send(r, false, text.toString(), "Deposit for reservation " + r.getReference(), text.toString());
    }

    private String when(ReservationEntity r) {
        return WHEN.format(r.getReservedAt().atZone(zone));
    }

    private String guestEmail(ReservationEntity r) {
        return r.getCustomerUserId() == null ? null
                : userRepository.findById(r.getCustomerUserId()).map(u -> u.getEmail()).orElse(null);
    }

    /** A templated email (Settings > Email), sent after commit by the template service. */
    private void email(ReservationEntity r, com.restaurantmanager.core.settings.EmailTemplateType type, java.util.Map<String, String> values) {
        emails.send(type, guestEmail(r), values);
    }

    /**
     * SMS and WhatsApp (and a plain email when {@code subject} is set). {@code carriesCode}: the message holds the
     * guest's reservation code, so the SMS always goes out; otherwise SMS/WhatsApp follow the reservation messages switch.
     */
    private void send(ReservationEntity r, boolean carriesCode, String text, String subject, String emailText) {
        String phone = r.getCustomerPhone();
        boolean messages = settings.notifications().reservationMessages();
        boolean sms = carriesCode || messages;
        String email = subject == null || !settings.email().enabled() ? null : guestEmail(r);
        Runnable delivery = () -> {
            if (sms) {
                try {
                    smsGateway.send(phone, text);
                } catch (RuntimeException ex) {
                    log.warn("Reservation SMS failed for {}: {}", r.getReference(), ex.getMessage());
                }
            }
            if (messages) {
                whatsAppService.sendMessage(phone, text);
            }
            if (email != null && !email.isBlank()) {
                try {
                    emailGateway.send(email, profile.displayName() + ": " + subject, emailText);
                } catch (RuntimeException ex) {
                    log.warn("Reservation email failed for {}: {}", r.getReference(), ex.getMessage());
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delivery.run();
                }
            });
        } else {
            delivery.run();
        }
    }
}
