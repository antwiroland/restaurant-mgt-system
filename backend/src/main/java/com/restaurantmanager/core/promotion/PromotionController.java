package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderType;
import com.restaurantmanager.core.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/promotions")
public class PromotionController {
    private final PromotionService promotionService;

    public PromotionController(PromotionService promotionService) {
        this.promotionService = promotionService;
    }

    /**
     * Retired: it priced a discount from values sent by the client. Discounts are computed by the server in
     * {@code POST /orders/quote} and when the order is placed.
     */
    @PostMapping("/apply")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public void applyPromo() {
        throw new ApiException(410, "This endpoint was retired. Send the promo code with the order or the order quote");
    }

    /** Is this code usable by this caller? The exact amount comes from the order quote. */
    @GetMapping("/codes/validate/{code}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public PromoValidationResponse validatePromo(@PathVariable String code,
                                                 @RequestParam @NotNull BigDecimal subtotal,
                                                 @RequestParam(required = false) OrderType type,
                                                 @RequestParam(required = false) UUID branchId,
                                                 @AuthenticationPrincipal UserPrincipal principal,
                                                 @RequestHeader(value = OrderChannel.HEADER, required = false) String clientChannel) {
        PromoCodeEntity promo = promotionService.validatePromo(code, subtotal, principal,
                OrderChannel.resolve(principal, clientChannel), type, branchId, Instant.now());
        return new PromoValidationResponse(promo.getCode(), promo.getDiscountType(), promo.getDiscountValue(), true,
                promo.getDescription(), promo.itemScoped(), promo.getMaxDiscount(), promo.getMinOrderAmount());
    }

    @PostMapping("/offers/free-items")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','CUSTOMER')")
    public FreeItemsResponse freeItems(@Valid @RequestBody FreeItemsRequest request) {
        return new FreeItemsResponse(promotionService.freeItemsFor(request.purchasedQuantity(), request.buyQty(), request.getQty()));
    }

    /** {@code itemScoped}: only some dishes are discounted, so the amount depends on the cart. */
    public record PromoValidationResponse(String code, DiscountType discountType, BigDecimal discountValue, boolean valid,
                                          String description, boolean itemScoped, BigDecimal maxDiscount,
                                          BigDecimal minOrderAmount) {}

    public record FreeItemsRequest(@Min(1) int purchasedQuantity, @Min(1) int buyQty, @Min(1) int getQty) {}

    public record FreeItemsResponse(int freeItems) {}
}
