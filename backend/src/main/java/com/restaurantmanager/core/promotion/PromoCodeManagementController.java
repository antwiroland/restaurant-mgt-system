package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/promotions/codes")
public class PromoCodeManagementController {
    private final PromoCodeManagementService promoCodeManagementService;

    public PromoCodeManagementController(PromoCodeManagementService promoCodeManagementService) {
        this.promoCodeManagementService = promoCodeManagementService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public List<PromoCodeManagementService.PromoCodeResponse> listPromoCodes() {
        return promoCodeManagementService.listPromoCodes();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public PromoCodeManagementService.PromoCodeResponse createPromoCode(
            @Valid @RequestBody PromoCodeManagementService.PromoCodeUpsertRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return promoCodeManagementService.createPromoCode(request, principal);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public PromoCodeManagementService.PromoCodeResponse updatePromoCode(
            @PathVariable UUID id,
            @Valid @RequestBody PromoCodeManagementService.PromoCodeUpsertRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return promoCodeManagementService.updatePromoCode(id, request, principal);
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public PromoCodeManagementService.PromoCodeResponse updatePromoCodeStatus(
            @PathVariable UUID id,
            @RequestBody PromoCodeManagementService.PromoCodeStatusRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return promoCodeManagementService.updatePromoCodeStatus(id, request.active(), principal);
    }

    /** Orders that used this code, newest first. */
    @GetMapping("/{id}/redemptions")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public List<PromoCodeManagementService.RedemptionResponse> redemptions(@PathVariable UUID id,
                                                                           @RequestParam(defaultValue = "100") int limit) {
        return promoCodeManagementService.redemptions(id, limit);
    }

    /** Uses and discount given per code for redemptions made in [from, to). */
    @GetMapping("/report")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER')")
    public PromoCodeManagementService.PromoReport report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return promoCodeManagementService.report(from, to);
    }
}
