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
 * Reservation messages to the guest over every channel we have: SMS (always), WhatsApp (when configured) and
 * email (when the guest has an account with an email). Messages go out only after the transaction commits, so a
 * rolled-back booking never sends a code. Delivery failures are logged, never thrown: the booking stands.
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
    private final String venueName;
    private final String manageUrl;
    private final ZoneId zone;

    public ReservationNotifier(SmsGateway smsGateway,
                               WhatsAppService whatsAppService,
                               EmailGateway emailGateway,
                               UserRepository userRepository,
                               @Value("${app.venue-name:Restaurant}") String venueName,
                               @Value("${app.public-web-url:http://localhost:3000}") String publicWebUrl,
                               @Value("${app.timezone:Africa/Accra}") String timezone) {
        this.smsGateway = smsGateway;
        this.whatsAppService = whatsAppService;
        this.emailGateway = emailGateway;
        this.userRepository = userRepository;
        this.venueName = venueName;
        this.manageUrl = publicWebUrl.replaceAll("/+$", "") + "/reserve/manage";
        this.zone = ZoneId.of(timezone);
    }

    public void reservationCreated(ReservationEntity r, String code) {
        String text = "%s: table for %d on %s is booked (ref %s). Your reservation code is %s. Use it to view or cancel at %s. Keep it private."
                .formatted(venueName, r.getPartySize(), when(r), r.getReference(), code, manageUrl);
        send(r, "Your reservation " + r.getReference(), text);
    }

    public void reservationConfirmed(ReservationEntity r) {
        send(r, "Reservation " + r.getReference() + " confirmed",
                "%s: your reservation %s on %s is confirmed (table %s)."
                        .formatted(venueName, r.getReference(), when(r), r.getTable().getNumber()));
    }

    public void reservationCancelled(ReservationEntity r) {
        send(r, "Reservation " + r.getReference() + " cancelled",
                "%s: reservation %s on %s has been cancelled.".formatted(venueName, r.getReference(), when(r)));
    }

    public void codeReissued(ReservationEntity r, String code) {
        send(r, "New code for reservation " + r.getReference(),
                "%s: your new reservation code for %s on %s is %s. Your previous code no longer works. Manage at %s."
                        .formatted(venueName, r.getReference(), when(r), code, manageUrl));
    }

    /** Deposit is due to confirm the booking; the guest pays from the manage page with their code. */
    public void depositDue(ReservationEntity r, java.math.BigDecimal amount, java.time.Instant payBy) {
        send(r, "Deposit for reservation " + r.getReference(),
                "%s: to confirm reservation %s on %s please pay the GHS %s deposit by %s at %s."
                        .formatted(venueName, r.getReference(), when(r), amount.toPlainString(),
                                TIME.format(payBy.atZone(zone)), manageUrl));
    }

    public void depositReceived(ReservationEntity r, java.math.BigDecimal amount) {
        send(r, "Deposit received for " + r.getReference(),
                "%s: we received your GHS %s deposit for reservation %s on %s. Thank you."
                        .formatted(venueName, amount.toPlainString(), r.getReference(), when(r)));
    }

    /** After a cancellation or no-show: what was refunded and what was kept. */
    public void depositSettled(ReservationEntity r, java.math.BigDecimal refunded, java.math.BigDecimal kept, boolean cashRefundDue) {
        StringBuilder text = new StringBuilder(venueName).append(": reservation ").append(r.getReference()).append(".");
        if (refunded.signum() > 0) {
            text.append(" GHS ").append(refunded.toPlainString()).append(" of your deposit has been refunded.");
        }
        if (cashRefundDue) {
            text.append(" Your cash deposit can be collected at the restaurant.");
        }
        if (kept.signum() > 0) {
            text.append(" GHS ").append(kept.toPlainString()).append(" was kept as a fee under our booking policy.");
        }
        send(r, "Deposit for reservation " + r.getReference(), text.toString());
    }

    private String when(ReservationEntity r) {
        return WHEN.format(r.getReservedAt().atZone(zone));
    }

    private void send(ReservationEntity r, String subject, String text) {
        String phone = r.getCustomerPhone();
        String email = r.getCustomerUserId() == null ? null
                : userRepository.findById(r.getCustomerUserId()).map(u -> u.getEmail()).orElse(null);
        Runnable delivery = () -> {
            try {
                smsGateway.send(phone, text);
            } catch (RuntimeException ex) {
                log.warn("Reservation SMS failed for {}: {}", r.getReference(), ex.getMessage());
            }
            whatsAppService.sendMessage(phone, text);
            if (email != null && !email.isBlank()) {
                try {
                    emailGateway.send(email, venueName + ": " + subject, text);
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
