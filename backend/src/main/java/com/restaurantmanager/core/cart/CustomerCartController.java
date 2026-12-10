package com.restaurantmanager.core.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in customer's own cart. */
@RestController
@RequestMapping("/cart")
@PreAuthorize("hasRole('CUSTOMER')")
public class CustomerCartController {
    private final CustomerCartService service;

    public CustomerCartController(CustomerCartService service) {
        this.service = service;
    }

    public record SaveCartRequest(@NotNull JsonNode payload, Long version) {
    }

    @GetMapping
    public CustomerCartService.CartResponse get(@AuthenticationPrincipal UserPrincipal principal) {
        return service.get(principal.userId());
    }

    @PutMapping
    public CustomerCartService.CartResponse save(@AuthenticationPrincipal UserPrincipal principal,
                                                 @RequestBody @jakarta.validation.Valid SaveCartRequest request) {
        return service.save(principal.userId(), request.payload(), request.version());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal UserPrincipal principal) {
        service.clear(principal.userId());
    }
}
