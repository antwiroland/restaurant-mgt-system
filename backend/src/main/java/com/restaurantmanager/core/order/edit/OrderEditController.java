package com.restaurantmanager.core.order.edit;

import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Staff: change the items of a placed order, preview the result first, and see past changes. */
@RestController
@RequestMapping("/orders/{orderId}")
@PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER')")
public class OrderEditController {
    private final OrderEditService service;

    public OrderEditController(OrderEditService service) {
        this.service = service;
    }

    /** The totals, refund or balance the edit would produce. Nothing is saved. */
    @PostMapping("/items/preview")
    public OrderEditResult preview(@PathVariable UUID orderId, @Valid @RequestBody OrderEditRequest request,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.preview(orderId, request, principal);
    }

    @PutMapping("/items")
    public OrderEditResult edit(@PathVariable UUID orderId, @Valid @RequestBody OrderEditRequest request,
                                @AuthenticationPrincipal UserPrincipal principal) {
        return service.edit(orderId, request, principal);
    }

    @GetMapping("/modifications")
    public List<OrderEditService.ModificationView> history(@PathVariable UUID orderId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.history(orderId, principal);
    }
}
