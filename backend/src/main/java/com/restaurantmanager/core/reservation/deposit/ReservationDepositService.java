package com.restaurantmanager.core.reservation.deposit;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.payment.PaymentEntity;
import com.restaurantmanager.core.payment.PaymentMethod;
import com.restaurantmanager.core.payment.PaymentRepository;
import com.restaurantmanager.core.payment.PaymentService;
import com.restaurantmanager.core.payment.PaymentStatus;
import com.restaurantmanager.core.payment.ReservationDepositPayments;
import com.restaurantmanager.core.payment.dto.PaymentInitiateResponse;
import com.restaurantmanager.core.reservation.ReservationEntity;
import com.restaurantmanager.core.reservation.ReservationNotifier;
import com.restaurantmanager.core.reservation.ReservationRepository;
import com.restaurantmanager.core.reservation.ReservationStatus;
import com.restaurantmanager.core.reservation.deposit.ReservationLedgerEntity.EntryType;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.FeeType;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.PaymentMode;
import com.restaurantmanager.core.reservation.deposit.ReservationPaymentSettingsEntity.ShortfallPolicy;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reservation deposits and cancellation / no-show fees.
 *
 * <p>Money only moves through {@link PaymentService} (the same provider, webhooks, refunds and cash drawers as
 * orders). Every movement is written to the append-only {@link ReservationLedgerEntity}; balances are derived from it,
 * and {@link ReservationEntity#getDepositStatus()} is a summary kept in step.
 */
@Service
public class ReservationDepositService implements ReservationDepositPayments {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReservationDepositService.class);
    private final ReservationPaymentSettingsRepository settingsRepository;
    private final ReservationLedgerRepository ledgerRepository;
    private final DepositApplicationRepository applicationRepository;
    private final ReservationRepository reservationRepository;
    private final PaymentService paymentService;
    private final PaymentRepository paymentRepository;
    private final ReservationNotifier notifier;
    private final AuditService auditService;
    private final UserRepository userRepository;

    public ReservationDepositService(ReservationPaymentSettingsRepository settingsRepository,
                                     ReservationLedgerRepository ledgerRepository,
                                     DepositApplicationRepository applicationRepository,
                                     ReservationRepository reservationRepository,
                                     PaymentService paymentService,
                                     PaymentRepository paymentRepository,
                                     ReservationNotifier notifier,
                                     AuditService auditService,
                                     UserRepository userRepository) {
        this.settingsRepository = settingsRepository;
        this.ledgerRepository = ledgerRepository;
        this.applicationRepository = applicationRepository;
        this.reservationRepository = reservationRepository;
        this.paymentService = paymentService;
        this.paymentRepository = paymentRepository;
        this.notifier = notifier;
        this.auditService = auditService;
        this.userRepository = userRepository;
    }

    // ------------------------------------------------------------------------------------------------- settings

    /** The policy for a branch: its own row, else the default (created on first use if missing). */
    @Transactional
    public ReservationPaymentSettingsEntity settingsForBranch(UUID branchId) {
        if (branchId != null) {
            var own = settingsRepository.findByBranchId(branchId);
            if (own.isPresent()) {
                return own.get();
            }
        }
        return settingsRepository.findFirstByBranchIdIsNull()
                .orElseGet(() -> settingsRepository.save(new ReservationPaymentSettingsEntity()));
    }

    public ReservationPaymentSettingsEntity settingsFor(ReservationEntity reservation) {
        var table = reservation.getTable();
        return settingsForBranch(table == null || table.getBranch() == null ? null : table.getBranch().getId());
    }

    /** Plain-language policy for guests and staff. */
    public static String describe(ReservationPaymentSettingsEntity s) {
        StringBuilder text = new StringBuilder();
        if (s.getPaymentMode() != PaymentMode.NONE && s.getDepositAmount().signum() > 0) {
            text.append(s.getPaymentMode() == PaymentMode.REQUIRED ? "A deposit of GHS " : "An optional deposit of GHS ")
                    .append(money(s.getDepositAmount()))
                    .append(s.getDepositType() == ReservationPaymentSettingsEntity.DepositType.PER_GUEST ? " per guest" : "")
                    .append(s.getMinPartySize() > 1 ? " is taken for parties of " + s.getMinPartySize() + " or more" : " is taken")
                    .append(s.isDepositDeductible() ? " and comes off your bill." : ".");
            if (s.getPaymentMode() == PaymentMode.REQUIRED) {
                text.append(" Unpaid bookings are released after ").append(s.getPaymentHoldMins()).append(" minutes.");
            }
            text.append(' ');
        }
        String window = humanMinutes(s.getFreeCancelWindowMins());
        if (s.getFreeCancelWindowMins() > 0) {
            text.append("Cancel free of charge up to ").append(window).append(" before your booking");
            text.append(s.isRefundWithinWindow() ? " (deposit refunded)." : " (the deposit is not refundable).");
        }
        String late = feeText(s.getLateCancelFeeType(), s.getLateCancelFeeValue());
        if (late != null) {
            text.append(" Later cancellations: ").append(late).append('.');
        }
        String noShow = feeText(s.getNoShowFeeType(), s.getNoShowFeeValue());
        if (noShow != null) {
            text.append(" No-shows: ").append(noShow).append('.');
        }
        return text.toString().trim();
    }

    // -------------------------------------------------------------------------------------------- new bookings

    /** Sets what a new booking owes. REQUIRED deposits hold the booking as PENDING_PAYMENT until paid. */
    public void prepare(ReservationEntity reservation, Instant now) {
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        BigDecimal due = s.depositFor(reservation.getPartySize());
        reservation.setDepositRequired(due);
        if (due.signum() <= 0) {
            reservation.setDepositStatus(DepositStatus.NONE);
            return;
        }
        reservation.setDepositStatus(DepositStatus.DUE);
        if (s.getPaymentMode() == PaymentMode.REQUIRED) {
            reservation.setStatus(ReservationStatus.PENDING_PAYMENT);
            Instant payBy = now.plus(Duration.ofMinutes(s.getPaymentHoldMins()));
            // Never hold past the booking itself.
            reservation.setPaymentDueBy(payBy.isAfter(reservation.getReservedAt()) ? reservation.getReservedAt() : payBy);
        }
    }

    /** Sent after a new booking is saved. */
    public void announce(ReservationEntity reservation) {
        if (reservation.getStatus() == ReservationStatus.PENDING_PAYMENT) {
            notifier.depositDue(reservation, reservation.getDepositRequired(), reservation.getPaymentDueBy());
        }
    }

    // ------------------------------------------------------------------------------------------------- paying

    /** Starts paying the deposit. Staff may take cash; guests pay online. */
    @Transactional
    public PaymentInitiateResponse pay(ReservationEntity reservation, PaymentMethod method, String momoPhone, UserPrincipal staff) {
        Instant now = Instant.now();
        if (!reservation.getStatus().isActive() || !reservation.getReservedAt().isAfter(now)) {
            throw new ApiException(409, "This reservation can no longer take a deposit");
        }
        if (reservation.getDepositRequired().signum() <= 0) {
            throw new ApiException(409, "No deposit is needed for this reservation");
        }
        if (balance(reservation.getId()).received().signum() > 0) {
            throw new ApiException(409, "The deposit has already been paid");
        }
        // One live attempt at a time: a new attempt (other number, other method) replaces any unfinished one.
        paymentService.voidOpenReservationDeposits(reservation.getId());
        return paymentService.startReservationDeposit(reservation.getId(), reservation.getDepositRequired(), method, momoPhone, staff);
    }

    /** "I've paid": asks the provider about an online deposit. */
    @Transactional
    public void verify(ReservationEntity reservation, UUID paymentId) {
        paymentService.verifyReservationDeposit(paymentId, reservation.getId());
    }

    /** Payment module callback: a deposit payment changed status (webhook, verify, reconciliation or cash). */
    @Override
    @Transactional
    public void onDepositStatusChanged(PaymentEntity payment, PaymentStatus previous) {
        if (payment.getStatus() != PaymentStatus.SUCCESS
                || ledgerRepository.existsByPaymentIdAndEntryType(payment.getId(), EntryType.DEPOSIT_RECEIVED)) {
            return;
        }
        ReservationEntity reservation = reservationRepository.findById(payment.getReservationId()).orElse(null);
        if (reservation == null) {
            return;
        }
        ledgerRepository.save(new ReservationLedgerEntity(reservation.getId(), EntryType.DEPOSIT_RECEIVED, payment.getAmount(),
                payment.getId(), null, payment.getMethod().name(), payment.getReceivedBy()));
        if (!reservation.getStatus().isActive()) {
            // The booking was released or cancelled before the money arrived: give it all back.
            BigDecimal refunded = refundHeld(reservation, payment.getAmount(),
                    payment.getMethod() == PaymentMethod.CASH ? payment.getReceivedBy() : null,
                    "Booking was no longer active when the deposit arrived");
            updateStatus(reservation);
            notifier.depositSettled(reservation, refunded, BigDecimal.ZERO, refunded.compareTo(payment.getAmount()) < 0);
            return;
        }
        reservation.setDepositStatus(DepositStatus.PAID);
        boolean confirmed = reservation.getStatus() == ReservationStatus.PENDING_PAYMENT;
        if (confirmed) {
            reservation.setStatus(ReservationStatus.CONFIRMED);
            reservation.setPaymentDueBy(null);
        }
        reservationRepository.save(reservation);
        auditService.log(payment.getReceivedBy() == null ? null : userRepository.findById(payment.getReceivedBy()).orElse(null),
                AuditAction.RESERVATION_DEPOSIT_CHANGED, "Reservation", reservation.getId(),
                "{\"event\":\"received\",\"amount\":\"%s\",\"method\":\"%s\"}".formatted(money(payment.getAmount()), payment.getMethod()), null);
        if (confirmed) {
            notifier.reservationConfirmed(reservation);
        } else {
            notifier.depositReceived(reservation, payment.getAmount());
        }
    }

    // --------------------------------------------------------------------------------- cancellation and no-show

    /** What cancelling now would do. No side effects. */
    @Transactional(readOnly = true)
    public DepositView.CancellationQuote quoteCancellation(ReservationEntity reservation, Instant now) {
        return outcome(reservation, settingsFor(reservation), cancellationFee(reservation, now), freeWindow(reservation, now), false);
    }

    /**
     * Settles the deposit of a booking that has just been cancelled. {@code actorId} is the staff member doing it
     * (null for a guest online); {@code waiveFees} lets staff refund everything (the restaurant cancelled).
     */
    @Transactional
    public DepositView.CancellationQuote settleCancellation(ReservationEntity reservation, Instant now, boolean waiveFees, UUID actorId) {
        paymentService.voidOpenReservationDeposits(reservation.getId());
        BigDecimal fee = waiveFees ? BigDecimal.ZERO : cancellationFee(reservation, now);
        boolean free = waiveFees || freeWindow(reservation, now);
        return settle(reservation, fee, free, waiveFees, actorId, waiveFees ? "Waived by staff" : free ? "Cancelled in time" : "Late cancellation fee");
    }

    /** Applies the no-show fee to a booking just marked NO_SHOW. */
    @Transactional
    public DepositView.CancellationQuote settleNoShow(ReservationEntity reservation, UUID actorId) {
        paymentService.voidOpenReservationDeposits(reservation.getId());
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        BigDecimal fee = ReservationPaymentSettingsEntity.fee(s.getNoShowFeeType(), s.getNoShowFeeValue(), reservation.getDepositRequired());
        return settle(reservation, fee, false, false, actorId, "No-show fee");
    }

    /** Staff: hand back whatever is still held on a closed booking (cash deposits, or a refund that was due). */
    @Transactional
    public BigDecimal refundRemaining(ReservationEntity reservation, UUID actorId) {
        if (reservation.getStatus().isActive() || reservation.getStatus() == ReservationStatus.SEATED) {
            throw new ApiException(409, "Cancel the reservation first, or take the deposit off the bill");
        }
        BigDecimal held = balance(reservation.getId()).held();
        if (held.signum() <= 0) {
            throw new ApiException(409, "Nothing is left to refund");
        }
        BigDecimal refunded = refundHeld(reservation, held, actorId, "Remaining deposit refunded by staff", false);
        updateStatus(reservation);
        audit(actorId, reservation, "refunded", refunded);
        return refunded;
    }

    // ---------------------------------------------------------------------------------------- deposit to bill

    /**
     * Takes the held deposit off an order's bill, once. Uses at most what is still owed; anything left over is
     * refunded (cash leftovers come out of the staff member's drawer).
     */
    @Transactional
    public DepositRequests.ApplyResult applyToOrder(ReservationEntity reservation, OrderEntity order, UUID staffId) {
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        if (!s.isDepositDeductible()) {
            throw new ApiException(409, "Deposits are not taken off the bill under the current policy");
        }
        if (reservation.getStatus() == ReservationStatus.CANCELLED || reservation.getStatus() == ReservationStatus.NO_SHOW) {
            throw new ApiException(409, "This reservation is " + reservation.getStatus().name().toLowerCase().replace('_', ' '));
        }
        applicationRepository.findByReservationId(reservation.getId()).ifPresent(existing -> {
            throw new ApiException(409, "This deposit was already used on order " + existing.getOrderId().toString().substring(0, 8).toUpperCase());
        });
        BigDecimal held = balance(reservation.getId()).held();
        if (held.signum() <= 0) {
            throw new ApiException(409, "There is no deposit held for this reservation");
        }
        BigDecimal owed = paymentService.outstandingOn(order);
        if (owed.signum() <= 0) {
            throw new ApiException(409, "This bill is already paid");
        }
        BigDecimal amount = held.min(owed);
        PaymentEntity credit = paymentService.recordDepositCredit(order, amount, reservation.getId(), staffId);
        applicationRepository.saveAndFlush(new DepositApplicationEntity(reservation.getId(), order.getId(), credit.getId(), amount, staffId));
        ledgerRepository.save(new ReservationLedgerEntity(reservation.getId(), EntryType.DEPOSIT_APPLIED, amount, credit.getId(),
                order.getId(), "Taken off the bill", staffId));
        BigDecimal leftover = held.subtract(amount);
        BigDecimal refunded = leftover.signum() > 0
                ? refundHeld(reservation, leftover, staffId, "Deposit was more than the bill")
                : BigDecimal.ZERO;
        updateStatus(reservation);
        audit(staffId, reservation, "applied", amount);
        return new DepositRequests.ApplyResult(reservation.getId(), reservation.getReference(), amount, refunded,
                paymentService.outstandingOn(order));
    }

    // ------------------------------------------------------------------------------------------------- views

    public record Balance(BigDecimal received, BigDecimal applied, BigDecimal refunded, BigDecimal retained,
                          BigDecimal outstanding, BigDecimal waived) {
        public BigDecimal held() {
            return received.subtract(applied).subtract(refunded).subtract(retained).max(BigDecimal.ZERO);
        }
    }

    @Transactional(readOnly = true)
    public Balance balance(UUID reservationId) {
        Map<EntryType, BigDecimal> totals = new EnumMap<>(EntryType.class);
        for (ReservationLedgerEntity entry : ledgerRepository.findByReservationIdOrderByCreatedAtAsc(reservationId)) {
            totals.merge(entry.getEntryType(), entry.getAmount(), BigDecimal::add);
        }
        return new Balance(total(totals, EntryType.DEPOSIT_RECEIVED), total(totals, EntryType.DEPOSIT_APPLIED),
                total(totals, EntryType.DEPOSIT_REFUNDED), total(totals, EntryType.FEE_RETAINED),
                total(totals, EntryType.FEE_OUTSTANDING), total(totals, EntryType.FEE_WAIVED));
    }

    @Transactional(readOnly = true)
    public DepositView view(ReservationEntity reservation, Instant now) {
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        if (reservation.getDepositRequired().signum() <= 0 && reservation.getDepositStatus() == DepositStatus.NONE) {
            // No deposit, but fees may still apply (they would be recorded as owed or waived).
            return new DepositView(BigDecimal.ZERO, DepositStatus.NONE, zero(), zero(), zero(), zero(), zero(), zero(), null,
                    s.isDepositDeductible(), false, describe(s),
                    reservation.getStatus().isActive() && reservation.getReservedAt().isAfter(now) ? quoteCancellation(reservation, now) : null);
        }
        Balance b = balance(reservation.getId());
        boolean closed = !reservation.getStatus().isActive() && reservation.getStatus() != ReservationStatus.SEATED;
        return new DepositView(
                reservation.getDepositRequired(),
                reservation.getDepositStatus(),
                b.received(),
                b.held(),
                b.applied(),
                b.refunded(),
                b.retained(),
                b.outstanding(),
                reservation.getStatus() == ReservationStatus.PENDING_PAYMENT ? reservation.getPaymentDueBy() : null,
                s.isDepositDeductible(),
                closed && b.held().signum() > 0,
                describe(s),
                reservation.getStatus().isActive() && reservation.getReservedAt().isAfter(now) ? quoteCancellation(reservation, now) : null);
    }

    @Transactional(readOnly = true)
    public List<DepositRequests.LedgerLine> ledger(UUID reservationId) {
        return ledgerRepository.findByReservationIdOrderByCreatedAtAsc(reservationId).stream()
                .map(e -> new DepositRequests.LedgerLine(e.getEntryType().name(), e.getAmount(), e.getPaymentId(), e.getOrderId(),
                        e.getNote(), e.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public DepositRequests.Report report(Instant from, Instant to) {
        if (from == null || to == null || !from.isBefore(to)) {
            throw new ApiException(400, "Choose a start date before the end date");
        }
        Map<EntryType, BigDecimal> totals = new EnumMap<>(EntryType.class);
        long received = 0;
        for (Object[] row : ledgerRepository.totalsByType(from, to)) {
            EntryType type = (EntryType) row[0];
            totals.put(type, new BigDecimal(row[2].toString()).setScale(2, RoundingMode.HALF_UP));
            if (type == EntryType.DEPOSIT_RECEIVED) {
                received = ((Number) row[1]).longValue();
            }
        }
        return new DepositRequests.Report(from, to, total(totals, EntryType.DEPOSIT_RECEIVED), total(totals, EntryType.DEPOSIT_APPLIED),
                total(totals, EntryType.DEPOSIT_REFUNDED), total(totals, EntryType.FEE_RETAINED),
                total(totals, EntryType.FEE_OUTSTANDING), total(totals, EntryType.FEE_WAIVED), received);
    }

    // ------------------------------------------------------------------------------------------------- internals

    private BigDecimal cancellationFee(ReservationEntity reservation, Instant now) {
        if (freeWindow(reservation, now)) {
            return BigDecimal.ZERO;
        }
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        return ReservationPaymentSettingsEntity.fee(s.getLateCancelFeeType(), s.getLateCancelFeeValue(), reservation.getDepositRequired());
    }

    private boolean freeWindow(ReservationEntity reservation, Instant now) {
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        return !now.isAfter(reservation.getReservedAt().minus(Duration.ofMinutes(s.getFreeCancelWindowMins())));
    }

    /**
     * Retained = min(fee, held); the rest of the held deposit is refunded, except that inside the free window a
     * non-refundable deposit is kept. A fee above the deposit is owed or waived per the shortfall policy.
     */
    private DepositView.CancellationQuote outcome(ReservationEntity reservation, ReservationPaymentSettingsEntity s, BigDecimal fee,
                                                  boolean free, boolean waived) {
        BigDecimal held = balance(reservation.getId()).held();
        BigDecimal kept = fee.min(held);
        BigDecimal refund = held.subtract(kept);
        if (free && !waived && !s.isRefundWithinWindow()) {
            kept = held;
            refund = BigDecimal.ZERO;
        }
        BigDecimal shortfall = fee.subtract(fee.min(held)).max(BigDecimal.ZERO);
        BigDecimal owed = s.getShortfallPolicy() == ShortfallPolicy.RECORD_OUTSTANDING ? shortfall : BigDecimal.ZERO;
        return new DepositView.CancellationQuote(free, refund, fee, kept, owed);
    }

    private DepositView.CancellationQuote settle(ReservationEntity reservation, BigDecimal fee, boolean free, boolean waived,
                                                 UUID actorId, String note) {
        ReservationPaymentSettingsEntity s = settingsFor(reservation);
        DepositView.CancellationQuote q = outcome(reservation, s, fee, free, waived);
        if (q.kept().signum() > 0) {
            ledgerRepository.save(new ReservationLedgerEntity(reservation.getId(), EntryType.FEE_RETAINED, q.kept(), null, null, note, actorId));
        }
        BigDecimal shortfall = fee.subtract(fee.min(q.kept().add(q.refund()))).max(BigDecimal.ZERO);
        if (shortfall.signum() > 0) {
            ledgerRepository.save(new ReservationLedgerEntity(reservation.getId(),
                    s.getShortfallPolicy() == ShortfallPolicy.RECORD_OUTSTANDING ? EntryType.FEE_OUTSTANDING : EntryType.FEE_WAIVED,
                    shortfall, null, null, note + " above the deposit", actorId));
        }
        BigDecimal refunded = q.refund().signum() > 0 ? refundHeld(reservation, q.refund(), actorId, note) : BigDecimal.ZERO;
        updateStatus(reservation);
        if (q.kept().signum() > 0 || q.refund().signum() > 0) {
            audit(actorId, reservation, "settled", q.kept());
            notifier.depositSettled(reservation, refunded, q.kept(), refunded.compareTo(q.refund()) < 0);
        }
        return new DepositView.CancellationQuote(q.free(), refunded, q.fee(), q.kept(), q.owed());
    }

    /**
     * Refunds up to {@code amount} of the held deposit through the payment module, newest payment first. Cash can
     * only be handed back by a staff member (it comes out of their drawer), so without one it stays held: refund due.
     */
    private BigDecimal refundHeld(ReservationEntity reservation, BigDecimal amount, UUID actorId, String reason) {
        return refundHeld(reservation, amount, actorId, reason, true);
    }

    /**
     * {@code keepOnProviderFailure}: when the provider does not take a refund, leave that money held (the booking
     * shows "refund due" and staff can retry) instead of failing the cancellation, no-show or payment it is part of.
     * A staff member pressing "refund" passes false and sees the provider's error.
     */
    private BigDecimal refundHeld(ReservationEntity reservation, BigDecimal amount, UUID actorId, String reason,
                                  boolean keepOnProviderFailure) {
        BigDecimal left = amount;
        for (PaymentEntity payment : paymentRepository.findByReservationIdOrderByCreatedAtDesc(reservation.getId())) {
            if (left.signum() <= 0) {
                break;
            }
            if (payment.getStatus() != PaymentStatus.SUCCESS || payment.refundableAmount().signum() <= 0) {
                continue;
            }
            if (payment.getMethod() == PaymentMethod.CASH && actorId == null) {
                continue;
            }
            BigDecimal take = left.min(payment.refundableAmount());
            try {
                paymentService.refund(payment.getId(), take, reason, actorId, actorId);
            } catch (com.restaurantmanager.core.payment.ProviderRefundException ex) {
                if (!keepOnProviderFailure) {
                    throw ex;
                }
                log.warn("Deposit refund of {} for reservation {} not taken by the provider; left as refund due: {}",
                        take, reservation.getReference(), ex.getMessage());
                audit(actorId, reservation, "refund failed at the payment provider (left as refund due)", take);
                continue;
            }
            ledgerRepository.save(new ReservationLedgerEntity(reservation.getId(), EntryType.DEPOSIT_REFUNDED, take, payment.getId(),
                    null, reason, actorId));
            left = left.subtract(take);
        }
        return amount.subtract(left);
    }

    private void updateStatus(ReservationEntity reservation) {
        Balance b = balance(reservation.getId());
        DepositStatus status;
        if (b.received().signum() <= 0) {
            status = reservation.getStatus().isActive() && reservation.getDepositRequired().signum() > 0 ? DepositStatus.DUE : DepositStatus.NONE;
        } else if (b.applied().signum() > 0) {
            status = DepositStatus.APPLIED;
        } else if (b.held().signum() > 0) {
            status = DepositStatus.PAID;
        } else if (b.retained().signum() > 0 && b.refunded().signum() > 0) {
            status = DepositStatus.PARTIALLY_REFUNDED;
        } else if (b.retained().signum() > 0) {
            status = DepositStatus.RETAINED;
        } else {
            status = DepositStatus.REFUNDED;
        }
        reservation.setDepositStatus(status);
        reservationRepository.save(reservation);
    }

    private void audit(UUID actorId, ReservationEntity reservation, String event, BigDecimal amount) {
        auditService.log(actorId == null ? null : userRepository.findById(actorId).orElse(null),
                AuditAction.RESERVATION_DEPOSIT_CHANGED, "Reservation", reservation.getId(),
                "{\"event\":\"%s\",\"amount\":\"%s\",\"reference\":\"%s\"}".formatted(event, money(amount), reservation.getReference()), null);
    }

    private static BigDecimal total(Map<EntryType, BigDecimal> totals, EntryType type) {
        return totals.getOrDefault(type, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String feeText(FeeType type, BigDecimal value) {
        return switch (type) {
            case NONE -> null;
            case FIXED -> "GHS " + money(value) + " fee";
            case PERCENT_OF_DEPOSIT -> value.compareTo(BigDecimal.valueOf(100)) >= 0
                    ? "the deposit is kept"
                    : value.stripTrailingZeros().toPlainString() + "% of the deposit is kept";
        };
    }

    private static String humanMinutes(int minutes) {
        if (minutes % 1440 == 0) {
            int days = minutes / 1440;
            return days == 1 ? "24 hours" : days + " days";
        }
        if (minutes % 60 == 0) {
            int hours = minutes / 60;
            return hours == 1 ? "1 hour" : hours + " hours";
        }
        return minutes + " minutes";
    }
}
