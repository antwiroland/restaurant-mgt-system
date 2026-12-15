package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.common.SecureCodes;
import com.restaurantmanager.core.reservation.dto.PublicReservationView;
import com.restaurantmanager.core.reservation.dto.ReservationCreateRequest;
import com.restaurantmanager.core.reservation.dto.ReservationResponse;
import com.restaurantmanager.core.reservation.dto.ReservationStatusUpdateRequest;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.table.RestaurantTableEntity;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class ReservationService {
    private static final int DEFAULT_DURATION_MINS = 90;
    /** Management code: "RSV-XXXXX-XXXXX", 10 Crockford characters = 50 bits. */
    static final String CODE_PREFIX = "RSV";
    static final int CODE_LENGTH = 10;
    private static final int MAX_CODE_ATTEMPTS = 5;
    /** Shown for any unknown, malformed or someone-else's code, so responses never reveal which codes exist. */
    private static final String NOT_FOUND = "Reservation not found. Check the code and try again";

    private final ReservationRepository reservationRepository;
    private final UserRepository userRepository;
    private final ReservationNotifier notifier;
    private final SecureCodes secureCodes;
    private final AuditService auditService;
    private final ReservationTableHolds tableHolds;
    private final com.restaurantmanager.core.reservation.deposit.ReservationDepositService deposits;
    private final com.restaurantmanager.core.settings.SettingsService settings;

    public ReservationService(ReservationRepository reservationRepository,
                              UserRepository userRepository,
                              ReservationNotifier notifier,
                              SecureCodes secureCodes,
                              AuditService auditService,
                              ReservationTableHolds tableHolds,
                              com.restaurantmanager.core.reservation.deposit.ReservationDepositService deposits,
                              com.restaurantmanager.core.settings.SettingsService settings) {
        this.settings = settings;
        this.reservationRepository = reservationRepository;
        this.userRepository = userRepository;
        this.notifier = notifier;
        this.secureCodes = secureCodes;
        this.auditService = auditService;
        this.tableHolds = tableHolds;
        this.deposits = deposits;
    }

    @Transactional
    public ReservationResponse create(ReservationCreateRequest request, UserPrincipal principal) {
        // Lock the table row so two simultaneous bookings for the same slot cannot both pass the clash check.
        RestaurantTableEntity table = reservationRepository.lockTable(request.tableId())
                .orElseThrow(() -> new ApiException(404, "Table not found"));
        // Settings > Tables (per branch): customers and guests may book online only while it is switched on; staff can always book.
        if ((principal == null || principal.role() == Role.CUSTOMER)
                && !settings.tables(table.getBranch() == null ? null : table.getBranch().getId()).onlineReservationsEnabled()) {
            throw new ApiException(403, "Online reservations are closed. Please call the restaurant to book.");
        }

        int durationMins = request.durationMins() == null ? DEFAULT_DURATION_MINS : request.durationMins();
        Instant requestedStart = request.reservedAt();
        Instant requestedEnd = request.reservedAt().plusSeconds(durationMins * 60L);
        if (reservationRepository.existsClash(table.getId(), requestedStart, requestedEnd, null)) {
            throw new ApiException(409, "Table already reserved for the selected time");
        }

        ReservationEntity reservation = new ReservationEntity();
        reservation.setTable(table);
        reservation.setPartySize(request.partySize());
        reservation.setReservedAt(request.reservedAt());
        reservation.setDurationMins(durationMins);
        reservation.setNotes(blankToNull(request.notes()));
        reservation.setStatus(ReservationStatus.PENDING);

        if (principal != null && principal.role() == Role.CUSTOMER) {
            UserEntity customer = userRepository.findById(principal.userId())
                    .orElseThrow(() -> new ApiException(401, "User not found"));
            reservation.setCustomerUserId(customer.getId());
            reservation.setCustomerName(valueOrFallback(request.customerName(), customer.getName()));
            reservation.setCustomerPhone(PhoneNormalizer.canonical(valueOrFallback(request.customerPhone(), customer.getPhone())));
        } else {
            if (request.customerName() == null || request.customerName().isBlank()) {
                throw new ApiException(400, "customerName is required for guest reservation");
            }
            if (request.customerPhone() == null || request.customerPhone().isBlank()) {
                throw new ApiException(400, "customerPhone is required for guest reservation");
            }
            reservation.setCustomerName(request.customerName().trim());
            reservation.setCustomerPhone(PhoneNormalizer.toE164(request.customerPhone()));
        }

        reservation.setReference(uniqueReference());
        String code = assignNewCode(reservation);
        deposits.prepare(reservation, Instant.now());
        ReservationEntity saved = reservationRepository.save(reservation);
        notifier.reservationCreated(saved, formatCode(code));
        deposits.announce(saved);
        return toResponse(saved, formatCode(code));
    }

    @Transactional(readOnly = true)
    public List<ReservationResponse> list(LocalDate date, UUID tableId) {
        return reservationRepository.findAll().stream()
                .filter(r -> tableId == null || r.getTable().getId().equals(tableId))
                .filter(r -> {
                    if (date == null) {
                        return true;
                    }
                    LocalDate reservationDate = r.getReservedAt().atOffset(ZoneOffset.UTC).toLocalDate();
                    return reservationDate.equals(date);
                })
                .sorted((a, b) -> a.getReservedAt().compareTo(b.getReservedAt()))
                .map(r -> toResponse(r, null))
                .toList();
    }

    /** The signed-in owner sees their reservations including their management codes. */
    @Transactional(readOnly = true)
    public List<ReservationResponse> listMine(UserPrincipal principal) {
        if (principal == null || principal.role() != Role.CUSTOMER) {
            throw new ApiException(403, "Customer access required");
        }
        return reservationRepository.findAllByCustomerUserIdOrderByReservedAtAsc(principal.userId()).stream()
                .map(r -> toResponse(r, secureCodes.decrypt(r.getManageCodeSealed()).map(ReservationService::formatCode).orElse(null)))
                .toList();
    }

    /** Public: find a reservation by its management code. Unknown and malformed codes get the same 404. */
    @Transactional(readOnly = true)
    public PublicReservationView lookupByCode(String code) {
        return toPublicView(requireByCode(code), Instant.now());
    }

    /** Public: cancel with the management code. Possession of the code is the proof of ownership. */
    @Transactional
    public PublicReservationView cancelByCode(String code, String reason, String ipAddress) {
        ReservationEntity reservation = requireByCode(code);
        Instant now = Instant.now();
        assertCancellable(reservation, now);
        markCancelled(reservation, reason, "CUSTOMER_CODE", null, ipAddress, now, false);
        return toPublicView(reservation, now);
    }

    @Transactional
    public ReservationResponse updateStatus(UUID id, ReservationStatusUpdateRequest request, UserPrincipal principal) {
        ReservationEntity reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Reservation not found"));
        ReservationStatus previous = reservation.getStatus();
        ReservationStatus next = request.status();
        if (previous == next) {
            return toResponse(reservation, null);
        }
        if (previous.isFinal()) {
            throw new ApiException(409, "Reservation is already " + previous.name().toLowerCase().replace('_', ' '));
        }
        UserEntity actor = principal == null ? null : userRepository.findById(principal.userId()).orElse(null);
        if (next == ReservationStatus.CANCELLED) {
            markCancelled(reservation, null, "STAFF", actor, null, Instant.now(), request.waiveFeesOrFalse());
            return toResponse(reservation, null);
        }
        if (next == ReservationStatus.PENDING_PAYMENT) {
            throw new ApiException(400, "A reservation waits for payment only when it is booked");
        }
        reservation.setStatus(next);
        if (previous == ReservationStatus.PENDING_PAYMENT) {
            reservation.setPaymentDueBy(null); // staff confirmed it without the deposit
        }
        ReservationEntity saved = reservationRepository.save(reservation);
        auditService.log(actor, AuditAction.RESERVATION_STATUS_CHANGED, "Reservation", saved.getId(),
                "{\"from\":\"%s\",\"to\":\"%s\"}".formatted(previous, next), null);
        if (next == ReservationStatus.NO_SHOW) {
            tableHolds.release(saved, Instant.now());
            if (!request.waiveFeesOrFalse()) {
                deposits.settleNoShow(saved, actor == null ? null : actor.getId());
            }
        }
        if (next == ReservationStatus.CONFIRMED) {
            notifier.reservationConfirmed(saved);
        }
        return toResponse(saved, null);
    }

    @Transactional
    public void cancel(UUID id, UserPrincipal principal) {
        ReservationEntity reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Reservation not found"));
        UserEntity actor = userRepository.findById(principal.userId()).orElse(null);
        Instant now = Instant.now();
        if (principal.role() == Role.CUSTOMER) {
            if (reservation.getCustomerUserId() == null || !reservation.getCustomerUserId().equals(principal.userId())) {
                throw new ApiException(403, "You can only cancel your own reservation");
            }
            assertCancellable(reservation, now);
            markCancelled(reservation, null, "CUSTOMER_ACCOUNT", null, null, now, false);
            return;
        }
        if (!reservation.getStatus().isActive()) {
            throw new ApiException(409, "Only pending or confirmed reservations can be cancelled");
        }
        markCancelled(reservation, null, "STAFF", actor, null, now, false);
    }

    /**
     * Staff: issue a fresh management code (e.g. the customer lost the SMS). The old code stops working; the new
     * one goes only to the phone on the reservation, never to the staff member.
     */
    @Transactional
    public ReservationResponse reissueCode(UUID id, UserPrincipal principal) {
        ReservationEntity reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ApiException(404, "Reservation not found"));
        if (reservation.getStatus().isFinal()) {
            throw new ApiException(409, "This reservation is closed");
        }
        String code = assignNewCode(reservation);
        ReservationEntity saved = reservationRepository.save(reservation);
        UserEntity actor = userRepository.findById(principal.userId()).orElse(null);
        auditService.log(actor, AuditAction.RESERVATION_CODE_REISSUED, "Reservation", saved.getId(), null, null);
        notifier.codeReissued(saved, formatCode(code));
        return toResponse(saved, null);
    }

    /** Releases bookings whose required deposit was not paid in time. Returns how many. */
    @Transactional
    public int releaseUnpaid(Instant now) {
        List<ReservationEntity> expired = reservationRepository.findByStatusAndPaymentDueByBefore(ReservationStatus.PENDING_PAYMENT, now);
        for (ReservationEntity reservation : expired) {
            markCancelled(reservation, "Deposit not paid in time", "PAYMENT_TIMEOUT", null, null, now, false);
        }
        return expired.size();
    }

    /** For the deposit endpoints: a reservation by management code (uniform 404). */
    @Transactional(readOnly = true)
    public ReservationEntity byCode(String code) {
        return requireByCode(code);
    }

    /** Staff and owners: a reservation by its reference ("R-XXXXXX") or management code. */
    @Transactional(readOnly = true)
    public ReservationEntity byReferenceOrCode(String value) {
        String trimmed = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        if (trimmed.startsWith("R-")) {
            return reservationRepository.findByReference(trimmed).orElseThrow(() -> new ApiException(404, NOT_FOUND));
        }
        return requireByCode(trimmed);
    }

    public PublicReservationView publicView(ReservationEntity reservation) {
        return toPublicView(reservation, Instant.now());
    }

    // ---------------------------------------------------------------------------------------------------------

    private ReservationEntity requireByCode(String rawCode) {
        String code = SecureCodes.canonical(rawCode, CODE_PREFIX, CODE_LENGTH).orElseThrow(() -> new ApiException(404, NOT_FOUND));
        for (String hash : secureCodes.candidateHashes(code)) {
            java.util.Optional<ReservationEntity> found = reservationRepository.findByManageCodeHash(hash);
            if (found.isPresent()) {
                ReservationEntity reservation = found.get();
                if (!hash.equals(secureCodes.hash(code))) {
                    // Stored under a previous secret: re-store under the current one (kept when the transaction writes).
                    reservation.setManageCodeHash(secureCodes.hash(code));
                    reservation.setManageCodeSealed(secureCodes.encrypt(code));
                }
                return reservation;
            }
        }
        throw new ApiException(404, NOT_FOUND);
    }

    private void assertCancellable(ReservationEntity reservation, Instant now) {
        if (!reservation.getStatus().isActive()) {
            throw new ApiException(409, switch (reservation.getStatus()) {
                case CANCELLED -> "This reservation is already cancelled";
                case SEATED, COMPLETED -> "This reservation has already been used";
                case NO_SHOW -> "This reservation has expired";
                default -> "This reservation can no longer be cancelled";
            });
        }
        if (!reservation.getReservedAt().isAfter(now)) {
            throw new ApiException(409, "This reservation has already started. Please contact the restaurant");
        }
    }

    /**
     * {@code actor} is staff (null when the guest cancels: cash deposits are then refunded at the counter). Staff
     * may waive the fee (the restaurant cancelled).
     */
    private void markCancelled(ReservationEntity reservation, String reason, String via, UserEntity actor,
                               String ipAddress, Instant now, boolean waiveFees) {
        ReservationStatus previous = reservation.getStatus();
        reservation.setStatus(ReservationStatus.CANCELLED);
        reservation.setCancelledAt(now);
        reservation.setCancelReason(blankToNull(reason));
        reservation.setCancelledVia(via);
        reservationRepository.save(reservation);
        tableHolds.release(reservation, now);
        deposits.settleCancellation(reservation, now, waiveFees, actor == null ? null : actor.getId());
        auditService.log(actor, AuditAction.RESERVATION_CANCELLED, "Reservation", reservation.getId(),
                "{\"reference\":\"%s\",\"via\":\"%s\",\"from\":\"%s\"}".formatted(reservation.getReference(), via, previous),
                ipAddress);
        notifier.reservationCancelled(reservation);
    }

    /** Sets a new random code on the reservation and returns it (canonical, unformatted). */
    private String assignNewCode(ReservationEntity reservation) {
        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = SecureCodes.random(CODE_LENGTH);
            String hash = secureCodes.hash(code);
            if (reservationRepository.existsByManageCodeHash(hash)) {
                continue; // astronomically unlikely at 50 bits; the unique index is the final guard
            }
            reservation.setManageCodeHash(hash);
            reservation.setManageCodeSealed(secureCodes.encrypt(code));
            return code;
        }
        throw new DataIntegrityViolationException("Could not allocate a unique reservation code");
    }

    private String uniqueReference() {
        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String reference = "R-" + SecureCodes.random(6);
            if (!reservationRepository.existsByReference(reference)) {
                return reference;
            }
        }
        throw new DataIntegrityViolationException("Could not allocate a unique reservation reference");
    }

    static String formatCode(String canonical) {
        return CODE_PREFIX + "-" + SecureCodes.group(canonical, 5);
    }

    private PublicReservationView toPublicView(ReservationEntity r, Instant now) {
        boolean cancellable = r.getStatus().isActive() && r.getReservedAt().isAfter(now);
        return new PublicReservationView(
                r.getReference(),
                r.getStatus(),
                r.getReservedAt(),
                r.getDurationMins(),
                r.getPartySize(),
                r.getTable().getNumber(),
                r.getTable().getZone(),
                r.getCustomerName(),
                PhoneNormalizer.mask(r.getCustomerPhone()),
                r.getNotes(),
                cancellable,
                r.getCancelledAt(),
                deposits.view(r, now));
    }

    private ReservationResponse toResponse(ReservationEntity reservation, String manageCode) {
        return new ReservationResponse(
                reservation.getId(),
                reservation.getTable().getId(),
                reservation.getTable().getNumber(),
                reservation.getCustomerName(),
                reservation.getCustomerPhone(),
                reservation.getPartySize(),
                reservation.getReservedAt(),
                reservation.getDurationMins(),
                reservation.getStatus(),
                reservation.getNotes(),
                reservation.getReference(),
                manageCode,
                reservation.getCancelledAt(),
                reservation.getDepositRequired(),
                reservation.getDepositStatus(),
                reservation.getStatus() == ReservationStatus.PENDING_PAYMENT ? reservation.getPaymentDueBy() : null);
    }

    private String valueOrFallback(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

}
