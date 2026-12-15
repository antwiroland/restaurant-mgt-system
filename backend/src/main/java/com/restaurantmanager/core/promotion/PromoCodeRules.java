package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Every rule a promo code can carry, checked in one place and without side effects. Order creation and cart quotes
 * both use it, so the price a customer is quoted is the price they are charged. Amounts are always computed here,
 * never taken from a client.
 */
public final class PromoCodeRules {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private PromoCodeRules() {
    }

    /** One order line: its dish, the dish's category and the line amount (price x quantity). */
    public record Line(UUID menuItemId, UUID categoryId, BigDecimal amount) {
    }

    /**
     * What the code is being applied to. {@code lines} may be null when unknown (code check before a cart exists), in
     * which case item scope is not checked; {@code branchId} and {@code channel} likewise. {@code customerPending}
     * is set when staff check a code before the customer is known: the customer rules are then left to order creation.
     */
    public record Context(BigDecimal amountAfterOffers,
                          List<Line> lines,
                          UUID branchId,
                          OrderChannel channel,
                          OrderType orderType,
                          BigDecimal deliveryFee,
                          UUID customerUserId,
                          String customerPhone,
                          long customerUses,
                          Instant now,
                          boolean customerPending) {
        public Context(BigDecimal amountAfterOffers, List<Line> lines, UUID branchId, OrderChannel channel, OrderType orderType,
                       BigDecimal deliveryFee, UUID customerUserId, String customerPhone, long customerUses, Instant now) {
            this(amountAfterOffers, lines, branchId, channel, orderType, deliveryFee, customerUserId, customerPhone,
                    customerUses, now, false);
        }
    }

    /** {@code itemDiscount} reduces the item subtotal; {@code deliveryFeeWaived} reduces the delivery fee. */
    public record Outcome(BigDecimal itemDiscount, BigDecimal deliveryFeeWaived) {
        public BigDecimal total() {
            return itemDiscount.add(deliveryFeeWaived);
        }
    }

    public static Outcome evaluate(PromoCodeEntity promo, Context ctx) {
        check(promo, ctx);
        if (promo.getDiscountType() == DiscountType.FREE_DELIVERY) {
            BigDecimal fee = ctx.deliveryFee() == null ? BigDecimal.ZERO : ctx.deliveryFee();
            return new Outcome(BigDecimal.ZERO, fee.setScale(2, RoundingMode.HALF_UP));
        }
        BigDecimal base = ctx.amountAfterOffers();
        if (promo.itemScoped() && ctx.lines() != null) {
            BigDecimal eligible = ctx.lines().stream()
                    .filter(line -> eligible(promo, line))
                    .map(Line::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            base = eligible.min(base);
        }
        BigDecimal discount = promo.getDiscountType() == DiscountType.PERCENTAGE
                ? base.multiply(promo.getDiscountValue()).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                : promo.getDiscountValue();
        if (promo.getMaxDiscount() != null) {
            discount = discount.min(promo.getMaxDiscount());
        }
        discount = discount.min(base).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return new Outcome(discount, BigDecimal.ZERO);
    }

    /** Throws a 400 explaining the first rule the code fails. */
    public static void check(PromoCodeEntity promo, Context ctx) {
        Instant now = ctx.now();
        if (!promo.isActive()) {
            throw new ApiException(400, "Invalid promo code");
        }
        if (promo.getStartsAt() != null && now.isBefore(promo.getStartsAt())) {
            throw new ApiException(400, "This promo code is not active yet");
        }
        if (promo.getExpiryDate() != null && !now.isBefore(promo.getExpiryDate())) {
            throw new ApiException(400, "Promo code expired");
        }
        if (promo.getUsageLimit() != null && promo.getUsageCount() >= promo.getUsageLimit()) {
            throw new ApiException(400, "Promo code usage limit reached");
        }
        if (ctx.channel() != null && !promo.channelSet().contains(ctx.channel())) {
            throw new ApiException(400, "This promo code can't be used for " + channelLabel(ctx.channel()));
        }
        if (!promo.getBranchIds().isEmpty() && (ctx.branchId() == null || !promo.getBranchIds().contains(ctx.branchId()))) {
            throw new ApiException(400, "This promo code is not valid at this branch");
        }
        if (promo.isCustomerSpecific() && !ctx.customerPending()
                && (ctx.customerUserId() == null || !promo.getCustomerUserIds().contains(ctx.customerUserId()))) {
            throw new ApiException(400, ctx.customerUserId() == null
                    ? "Sign in to use this promo code"
                    : "This promo code is not available for your account");
        }
        if (promo.getPerCustomerLimit() != null && !ctx.customerPending()) {
            if (ctx.customerUserId() == null && ctx.customerPhone() == null) {
                throw new ApiException(400, "Sign in or add a phone number to use this promo code");
            }
            if (ctx.customerUses() >= promo.getPerCustomerLimit()) {
                throw new ApiException(400, promo.getPerCustomerLimit() == 1
                        ? "You have already used this promo code"
                        : "You have used this promo code the maximum number of times");
            }
        }
        if (promo.getDiscountType() == DiscountType.FREE_DELIVERY && ctx.orderType() != null && ctx.orderType() != OrderType.DELIVERY) {
            throw new ApiException(400, "This promo code is for delivery orders");
        }
        if (ctx.amountAfterOffers().compareTo(promo.getMinOrderAmount()) < 0) {
            throw new ApiException(400, "Minimum order amount not met (" + promo.getMinOrderAmount().setScale(2, RoundingMode.HALF_UP) + ")");
        }
        if (promo.itemScoped() && ctx.lines() != null && ctx.lines().stream().noneMatch(line -> eligible(promo, line))) {
            throw new ApiException(400, "This promo code doesn't apply to any items in your order");
        }
    }

    static boolean eligible(PromoCodeEntity promo, Line line) {
        return promo.getMenuItemIds().contains(line.menuItemId())
                || (line.categoryId() != null && promo.getCategoryIds().contains(line.categoryId()));
    }

    private static String channelLabel(OrderChannel channel) {
        return switch (channel) {
            case POS -> "in-store orders";
            case WEB -> "website orders";
            case MOBILE -> "app orders";
            case QR -> "table QR orders";
        };
    }
}
