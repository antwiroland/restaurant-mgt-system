package com.restaurantmanager.core.kds;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import com.restaurantmanager.core.security.UserPrincipal;

@RestController
@RequestMapping("/kds")
public class KdsController {
    private final KdsService kdsService;
    private final com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccess;

    public KdsController(KdsService kdsService, com.restaurantmanager.core.kitchen.KitchenAccessService kitchenAccess) {
        this.kdsService = kdsService;
        this.kitchenAccess = kitchenAccess;
    }

    /** The kitchen display: kitchen staff (kitchen.orders.view), not the till. */
    @GetMapping("/board")
    @PreAuthorize("isAuthenticated()")
    public KdsBoardResponse board(@RequestParam(required = false) UUID branchId,
                                  @RequestParam(required = false) String station,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        kitchenAccess.require(principal, com.restaurantmanager.core.kitchen.KitchenPermission.VIEW_ORDERS);
        return kdsService.board(branchId, station, principal);
    }
}
