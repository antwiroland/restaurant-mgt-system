package com.restaurantmanager.core.reservation.deposit;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.order.OrderEntity;
import com.restaurantmanager.core.order.OrderRepository;
import com.restaurantmanager.core.payment.PaymentMethod;
import com.restaurantmanager.core.payment.dto.PaymentInitiateResponse;
import com.restaurantmanager.core.reservation.ReservationEntity;
import com.restaurantmanager.core.reservation.ReservationRepository;
import com.restaurantmanager.core.reservation.ReservationService;
import com.restaurantmanager.core.reservation.dto.PublicReservationView;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.table.RestaurantTableRepository;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Reservation deposits: policy, paying, refunds, taking a deposit off a bill, settings and the report. */
@RestController
public class ReservationDepositController {
    private final ReservationDepositService deposits;
    private final ReservationService reservationService;
    private final ReservationRepository reservationRepository;
    private final RestaurantTableRepository tableRepository;
    private final OrderRepository orderRepository;
    private final BranchRepository branchRepository;
    private final ReservationPaymentSettingsRepository settingsRepository;
    private final AuditService auditService;
    private final UserRepository userRepository;

    public ReservationDepositController(ReservationDepositService deposits, ReservationService reservationService,
                                        ReservationRepository reservationRepository, RestaurantTableRepository tableRepository,
                                        OrderRepository orderRepository, BranchRepository branchRepository,
                                        ReservationPaymentSettingsRepository settingsRepository, AuditService auditService,
                                        UserRepository userRepository) {
        this.deposits = deposits;
        this.reservationService = reservationService;
        this.reservationRepository = reservationRepository;
        this.tableRepository = tableRepository;
        this.orderRepository = orderRepository;
        this.branchRepository = branchRepository;
        this.settingsRepository = settingsRepository;
        this.auditService = auditService;
        this.userRepository = userRepository;
    }

    /** Public: what booking this table for this many guests would need (shown before the guest books). */
    @GetMapping("/reservations/deposit-policy")
    @Transactional
    public DepositRequests.Policy policy(@RequestParam(required = false) UUID tableId, @RequestParam(defaultValue = "1") int partySize) {
        UUID branchId = null;
        if (tableId != null) {
            var table = tableRepository.findById(tableId).orElseThrow(() -> new ApiException(404, "Table not found"));
            branchId = table.getBranch() == null ? null : table.getBranch().getId();
        }
        ReservationPaymentSettingsEntity s = deposits.settingsForBranch(branchId);
        return new DepositRequests.Policy(s.getPaymentMode(), s.depositFor(Math.max(1, partySize)), s.isDepositDeductible(),
                s.getPaymentHoldMins(), ReservationDepositService.describe(s));
    }

    /** Public: pay the deposit online with the management code. */
    @PostMapping("/reservations/lookup/deposit/pay")
    @Transactional
    public PaymentInitiateResponse payByCode(@Valid @RequestBody DepositRequests.Pay request) {
        if (request.code() == null || request.code().isBlank()) {
            throw new ApiException(400, "code is required");
        }
        requireOnline(request.method());
        return deposits.pay(reservationService.byCode(request.code()), request.method(), request.momoPhone(), null);
    }

    /** Public: "I've paid" — checks an online deposit with the provider and returns the updated booking. */
    @PostMapping("/reservations/lookup/deposit/verify")
    @Transactional
    public PublicReservationView verifyByCode(@Valid @RequestBody DepositRequests.Verify request) {
        ReservationEntity reservation = reservationService.byCode(request.code());
        deposits.verify(reservation, request.paymentId());
        return reservationService.publicView(reservationRepository.findById(reservation.getId()).orElseThrow());
    }

    /** Signed-in owner (online) or staff (any method, including cash at the counter). */
    @PostMapping("/reservations/{id}/deposit/pay")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    @Transactional
    public PaymentInitiateResponse pay(@PathVariable UUID id, @Valid @RequestBody DepositRequests.Pay request,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        ReservationEntity reservation = reservationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Reservation not found"));
        if (principal.role() == Role.CUSTOMER) {
            if (!principal.userId().equals(reservation.getCustomerUserId())) {
                throw new ApiException(404, "Reservation not found");
            }
            requireOnline(request.method());
            return deposits.pay(reservation, request.method(), request.momoPhone(), null);
        }
        return deposits.pay(reservation, request.method(), request.momoPhone(), principal);
    }

    public record StaffDepositView(DepositView deposit, List<DepositRequests.LedgerLine> ledger) {
    }

    @GetMapping("/reservations/{id}/deposit")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    @Transactional
    public StaffDepositView view(@PathVariable UUID id) {
        ReservationEntity reservation = reservationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Reservation not found"));
        return new StaffDepositView(deposits.view(reservation, Instant.now()), deposits.ledger(id));
    }

    /** Hand back what is still held on a closed booking (a cash deposit, or a refund that could not go online). */
    @PostMapping("/reservations/{id}/deposit/refund")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @Transactional
    public StaffDepositView refund(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        ReservationEntity reservation = reservationRepository.findById(id).orElseThrow(() -> new ApiException(404, "Reservation not found"));
        deposits.refundRemaining(reservation, principal.userId());
        return new StaffDepositView(deposits.view(reservation, Instant.now()), deposits.ledger(id));
    }

    /** Take a reservation's deposit off this order's bill. */
    @PostMapping("/orders/{orderId}/reservation-deposit")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    @Transactional
    public DepositRequests.ApplyResult apply(@PathVariable UUID orderId, @Valid @RequestBody DepositRequests.Apply request,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        OrderEntity order = orderRepository.findById(orderId).orElseThrow(() -> new ApiException(404, "Order not found"));
        ReservationEntity reservation = reservationService.byReferenceOrCode(request.reservation());
        return deposits.applyToOrder(reservation, order, principal.userId());
    }

    // --------------------------------------------------------------------------------------------- settings

    /** The policy for a branch (its override, or the default when none). No branch = the default. */
    @GetMapping("/reservations/payment-settings")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @Transactional
    public DepositRequests.SettingsResponse settings(@RequestParam(required = false) UUID branchId) {
        return toResponse(deposits.settingsForBranch(branchId));
    }

    @PutMapping("/reservations/payment-settings")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    @Transactional
    public DepositRequests.SettingsResponse saveSettings(@RequestParam(required = false) UUID branchId,
                                                         @Valid @RequestBody DepositRequests.Settings body,
                                                         @AuthenticationPrincipal UserPrincipal principal) {
        if (branchId != null && !branchRepository.existsById(branchId)) {
            throw new ApiException(404, "Branch not found");
        }
        if (body.paymentMode() != ReservationPaymentSettingsEntity.PaymentMode.NONE && body.depositAmount().signum() <= 0) {
            throw new ApiException(400, "Set a deposit amount, or turn deposits off");
        }
        for (var pair : List.of(new Object[]{body.lateCancelFeeType(), body.lateCancelFeeValue()},
                new Object[]{body.noShowFeeType(), body.noShowFeeValue()})) {
            if (pair[0] == ReservationPaymentSettingsEntity.FeeType.PERCENT_OF_DEPOSIT
                    && ((java.math.BigDecimal) pair[1]).compareTo(java.math.BigDecimal.valueOf(100)) > 0) {
                throw new ApiException(400, "A fee cannot be more than 100% of the deposit");
            }
        }
        ReservationPaymentSettingsEntity s = (branchId == null
                ? settingsRepository.findFirstByBranchIdIsNull()
                : settingsRepository.findByBranchId(branchId)).orElseGet(() -> {
            ReservationPaymentSettingsEntity created = new ReservationPaymentSettingsEntity();
            created.setBranchId(branchId);
            return created;
        });
        s.setPaymentMode(body.paymentMode());
        s.setDepositType(body.depositType());
        s.setDepositAmount(body.depositAmount().setScale(2, java.math.RoundingMode.HALF_UP));
        s.setMinPartySize(body.minPartySize());
        s.setPaymentHoldMins(body.paymentHoldMins());
        s.setDepositDeductible(body.depositDeductible());
        s.setFreeCancelWindowMins(body.freeCancelWindowMins());
        s.setRefundWithinWindow(body.refundWithinWindow());
        s.setLateCancelFeeType(body.lateCancelFeeType());
        s.setLateCancelFeeValue(body.lateCancelFeeValue().setScale(2, java.math.RoundingMode.HALF_UP));
        s.setNoShowFeeType(body.noShowFeeType());
        s.setNoShowFeeValue(body.noShowFeeValue().setScale(2, java.math.RoundingMode.HALF_UP));
        s.setShortfallPolicy(body.shortfallPolicy());
        s.setUpdatedBy(principal.userId());
        ReservationPaymentSettingsEntity saved = settingsRepository.save(s);
        auditService.log(userRepository.findById(principal.userId()).orElse(null), AuditAction.RESERVATION_DEPOSIT_CHANGED,
                "ReservationPaymentSettings", saved.getId(),
                "{\"event\":\"settings\",\"branchId\":%s,\"mode\":\"%s\",\"amount\":\"%s\"}".formatted(
                        branchId == null ? "null" : "\"" + branchId + "\"", saved.getPaymentMode(), saved.getDepositAmount()), null);
        return toResponse(saved);
    }

    @GetMapping("/reservations/deposits/report")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public DepositRequests.Report report(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                         @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return deposits.report(from, to);
    }

    private static void requireOnline(PaymentMethod method) {
        if (method != PaymentMethod.MOBILE_MONEY && method != PaymentMethod.CARD) {
            throw new ApiException(400, "Pay the deposit with Mobile Money or card");
        }
    }

    private static DepositRequests.SettingsResponse toResponse(ReservationPaymentSettingsEntity s) {
        return new DepositRequests.SettingsResponse(s.getId(), s.getBranchId(), new DepositRequests.Settings(
                s.getPaymentMode(), s.getDepositType(), s.getDepositAmount(), s.getMinPartySize(), s.getPaymentHoldMins(),
                s.isDepositDeductible(), s.getFreeCancelWindowMins(), s.isRefundWithinWindow(), s.getLateCancelFeeType(),
                s.getLateCancelFeeValue(), s.getNoShowFeeType(), s.getNoShowFeeValue(), s.getShortfallPolicy()),
                ReservationDepositService.describe(s), s.getUpdatedAt());
    }
}
