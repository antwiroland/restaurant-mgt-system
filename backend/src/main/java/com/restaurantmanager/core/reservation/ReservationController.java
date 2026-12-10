package com.restaurantmanager.core.reservation;

import com.restaurantmanager.core.reservation.dto.ReservationCreateRequest;
import com.restaurantmanager.core.reservation.dto.PublicReservationView;
import com.restaurantmanager.core.reservation.dto.ReservationCodeRequest;
import com.restaurantmanager.core.reservation.dto.ReservationResponse;
import com.restaurantmanager.core.reservation.dto.ReservationStatusUpdateRequest;
import com.restaurantmanager.core.common.Pagination;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/reservations")
public class ReservationController {
    private static final java.util.Map<String, String> RETIRED = java.util.Map.of(
            "message", "Phone lookup has been retired. Use the reservation code from your confirmation message, or update the app.");

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReservationResponse create(@Valid @RequestBody ReservationCreateRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        return reservationService.create(request, principal);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public ResponseEntity<List<ReservationResponse>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) UUID tableId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        List<ReservationResponse> all = reservationService.list(date, tableId);
        Pagination.Params params = Pagination.from(page, size);
        List<ReservationResponse> data = Pagination.slice(all, params);
        return ResponseEntity.ok()
                .headers(Pagination.headers(all.size(), params))
                .body(data);
    }

    @GetMapping("/mine")
    @PreAuthorize("hasRole('CUSTOMER')")
    public List<ReservationResponse> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return reservationService.listMine(principal);
    }

    /** Public: view a reservation with its management code (rate limited; unknown codes get a uniform 404). */
    @PostMapping("/lookup")
    public PublicReservationView lookupByCode(@Valid @RequestBody ReservationCodeRequest request) {
        return reservationService.lookupByCode(request.code());
    }

    /** Public: cancel with the management code. */
    @PostMapping("/lookup/cancel")
    public PublicReservationView cancelByCode(@Valid @RequestBody ReservationCodeRequest request,
                                              jakarta.servlet.http.HttpServletRequest servletRequest) {
        return reservationService.cancelByCode(request.code(), request.reason(), servletRequest.getRemoteAddr());
    }

    /** Retired: phone-only lookup let anyone list another person's bookings. Use the reservation code. */
    @PostMapping("/guest/lookup")
    @ResponseStatus(HttpStatus.GONE)
    public java.util.Map<String, String> retiredGuestLookup() {
        return RETIRED;
    }

    /** Retired: see {@link #retiredGuestLookup()}. */
    @PostMapping("/{id}/guest-cancel")
    @ResponseStatus(HttpStatus.GONE)
    public java.util.Map<String, String> retiredGuestCancel(@PathVariable String id) {
        return RETIRED;
    }

    /** Staff: send the guest a fresh management code (the old one stops working). */
    @PostMapping("/{id}/code/reissue")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public ReservationResponse reissueCode(@PathVariable UUID id, @AuthenticationPrincipal UserPrincipal principal) {
        return reservationService.reissueCode(id, principal);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
    public ReservationResponse updateStatus(@PathVariable UUID id,
                                            @Valid @RequestBody ReservationStatusUpdateRequest request,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        return reservationService.updateStatus(id, request, principal);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public void cancel(@PathVariable UUID id,
                       @AuthenticationPrincipal UserPrincipal principal) {
        reservationService.cancel(id, principal);
    }
}
