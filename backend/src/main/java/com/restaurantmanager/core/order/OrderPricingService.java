package com.restaurantmanager.core.order;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.loyalty.LoyaltyAccountService;
import com.restaurantmanager.core.promotion.MenuOfferEntity;
import com.restaurantmanager.core.promotion.MenuOfferRepository;
import com.restaurantmanager.core.promotion.OfferEngine;
import com.restaurantmanager.core.menu.MenuItemEntity;
import com.restaurantmanager.core.menu.MenuItemRepository;
import org.springframework.beans.factory.annotation.Value;
import com.restaurantmanager.core.promotion.PromoCodeEntity;
import com.restaurantmanager.core.promotion.PromoCodeRepository;
import com.restaurantmanager.core.promotion.PromoCodeRules;
import com.restaurantmanager.core.promotion.PromoRedemptionEntity;
import com.restaurantmanager.core.promotion.PromoRedemptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Applies discounts to a freshly created order, in this order:
 * menu offers (see {@link OfferEngine}), then promo code (on the post-offer amount), then loyalty points.
 */
@Service
public class OrderPricingService {
    private final MenuOfferRepository menuOfferRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final LoyaltyAccountService loyaltyAccountService;
    private final com.restaurantmanager.core.billing.BillingService billingService;
    private final PromoRedemptionRepository redemptionRepository;
    private final MenuItemRepository menuItemRepository;
    private final ZoneId zone;

    public OrderPricingService(MenuOfferRepository menuOfferRepository,
                               PromoCodeRepository promoCodeRepository,
                               LoyaltyAccountService loyaltyAccountService,
                               com.restaurantmanager.core.billing.BillingService billingService,
                               MenuItemRepository menuItemRepository,
                               PromoRedemptionRepository redemptionRepository,
                               @Value("${app.timezone:Africa/Accra}") String timeZone) {
        this.redemptionRepository = redemptionRepository;
        this.menuItemRepository = menuItemRepository;
        this.zone = ZoneId.of(timeZone);
        this.menuOfferRepository = menuOfferRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.loyaltyAccountService = loyaltyAccountService;
        this.billingService = billingService;
    }

    @Transactional
    public void applyDiscounts(OrderEntity order, List<OrderItemEntity> items, String promoCode, Integer loyaltyPointsToRedeem) {
        BigDecimal subtotal = order.getSubtotal();
        Instant now = Instant.now();

        BigDecimal offerDiscount = offers(items, branchId(order), now).discount().min(subtotal);
        order.setOfferDiscount(offerDiscount);

        BigDecimal afterOffers = subtotal.subtract(offerDiscount);
        if (promoCode != null && !promoCode.isBlank()) {
            UUID promoId = promoCodeRepository.findByCodeIgnoreCase(promoCode.trim())
                    .map(PromoCodeEntity::getId)
                    .orElseThrow(() -> new ApiException(400, "Invalid promo code"));
            // Lock the code: concurrent orders by the same customer queue here, so the per-customer count is exact.
            PromoCodeEntity promo = promoCodeRepository.lockById(promoId)
                    .orElseThrow(() -> new ApiException(400, "Invalid promo code"));
            PromoCodeRules.Outcome outcome = PromoCodeRules.evaluate(promo, promoContext(order, items, afterOffers, promo, now));
            if (promoCodeRepository.consumeUsage(promo.getId()) == 0) {
                throw new ApiException(400, "Promo code usage limit reached");
            }
            applyOutcome(order, promo.getCode(), outcome);
            // One redemption row per order: an edited order re-applies its code on the same row.
            PromoRedemptionEntity redemption = redemptionRepository.findByOrderId(order.getId()).orElseGet(PromoRedemptionEntity::new);
            redemption.setStatus(PromoRedemptionEntity.Status.APPLIED);
            redemption.setReversedAt(null);
            redemption.setPromoCodeId(promo.getId());
            redemption.setOrderId(order.getId());
            redemption.setCustomerUserId(order.getCustomerUserId());
            redemption.setCustomerPhone(order.getCustomerPhone());
            redemption.setChannel(order.getChannel() == null ? null : order.getChannel().name());
            redemption.setBranchId(branchId(order));
            redemption.setDiscountAmount(outcome.itemDiscount());
            redemption.setDeliveryFeeWaived(outcome.deliveryFeeWaived());
            redemptionRepository.save(redemption);
        }

        int requestedPoints = loyaltyPointsToRedeem == null ? 0 : loyaltyPointsToRedeem;
        if (requestedPoints > 0) {
            if (order.getCustomerUserId() == null) {
                throw new ApiException(400, "Loyalty points can only be redeemed by a signed-in customer");
            }
            BigDecimal payable = afterOffers.subtract(order.getPromoDiscount()).add(order.getDeliveryFee());
            LoyaltyAccountService.OrderRedemption redemption = loyaltyAccountService.redeemForOrder(
                    order.getCustomerUserId(), requestedPoints, payable, order.getId().toString());
            order.setLoyaltyPointsRedeemed(redemption.pointsRedeemed());
            order.setLoyaltyDiscount(redemption.discount());
        }

        billingService.apply(order);
    }

    @Transactional
    public void setTip(OrderEntity order, BigDecimal amount, BigDecimal percent) {
        billingService.setTip(order, amount, percent);
    }

    @Transactional(readOnly = true)
    public java.util.Map<java.util.UUID, List<com.restaurantmanager.core.billing.BillingService.TaxLine>> taxLines(
            java.util.Collection<java.util.UUID> orderIds) {
        return billingService.taxLines(orderIds);
    }

    /** Recomputes service charge, taxes and total after any change to discounts, fees or tip. */
    @Transactional
    public void reprice(OrderEntity order) {
        billingService.apply(order);
    }

    /**
     * Side-effect free estimate for a cart: offers, promo (validated, not consumed), loyalty (capped by the
     * customer's balance), then service charge and taxes. Fills the given transient order.
     */
    @Transactional(readOnly = true)
    public Quote quote(OrderEntity order, List<OrderItemEntity> items, String promoCode, Integer loyaltyPointsToRedeem) {
        BigDecimal subtotal = order.getSubtotal();
        Instant now = Instant.now();
        OfferEngine.Result offers = offers(items, branchId(order), now);
        BigDecimal offer = offers.discount().min(subtotal);
        order.setOfferDiscount(offer);
        BigDecimal afterOffers = subtotal.subtract(offer);
        if (promoCode != null && !promoCode.isBlank()) {
            PromoCodeEntity promo = promoCodeRepository.findByCodeIgnoreCase(promoCode.trim())
                    .orElseThrow(() -> new ApiException(400, "Invalid promo code"));
            applyOutcome(order, promo.getCode(), PromoCodeRules.evaluate(promo, promoContext(order, items, afterOffers, promo, now)));
        }
        int points = loyaltyPointsToRedeem == null ? 0 : loyaltyPointsToRedeem;
        if (points > 0 && order.getCustomerUserId() != null) {
            BigDecimal payable = afterOffers.subtract(order.getPromoDiscount()).add(order.getDeliveryFee());
            var rules = loyaltyAccountService.rules();
            if (rules.enabled() && points >= rules.minRedeemPoints()) {
                BigDecimal cap = payable.multiply(BigDecimal.valueOf(rules.maxRedeemPercent()))
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.DOWN);
                int usable = Math.min(points, loyaltyAccountService.balance(order.getCustomerUserId()));
                BigDecimal discount = rules.pointValue().multiply(BigDecimal.valueOf(usable)).min(cap).setScale(2, RoundingMode.DOWN);
                order.setLoyaltyDiscount(discount);
                order.setLoyaltyPointsRedeemed(discount.divide(rules.pointValue(), 0, RoundingMode.DOWN).intValue());
            }
        }
        order.recalculateTotal();
        var breakdown = billingService.preview(order.getType(), order.discountedSubtotal(), order.getDeliveryFee());
        order.setServiceCharge(breakdown.serviceCharge());
        order.setTaxTotal(breakdown.taxTotal());
        order.setTaxInclusive(breakdown.taxInclusive());
        order.recalculateTotal();
        return new Quote(breakdown, offers.applied(), offers.hints());
    }

    /** A cart estimate: taxes and charges, the offers that applied, and suggestions to complete a deal. */
    public record Quote(com.restaurantmanager.core.billing.BillingService.Breakdown breakdown,
                        List<OfferEngine.AppliedOffer> appliedOffers,
                        List<OfferEngine.Hint> offerHints) {
    }

    /** Releases promo usage and returns redeemed loyalty points for an order cancelled/voided before payment. */
    @Transactional
    public void releaseDiscounts(OrderEntity order) {
        if (order.getPromoCode() != null) {
            var redemption = redemptionRepository.findByOrderId(order.getId());
            if (redemption.isPresent()) {
                PromoRedemptionEntity r = redemption.get();
                if (r.getStatus() == PromoRedemptionEntity.Status.APPLIED) {
                    r.setStatus(PromoRedemptionEntity.Status.REVERSED);
                    r.setReversedAt(Instant.now());
                    redemptionRepository.save(r);
                    promoCodeRepository.releaseUsageById(r.getPromoCodeId());
                }
            } else {
                promoCodeRepository.releaseUsage(order.getPromoCode()); // orders from before redemption records
            }
        }
        if (order.getLoyaltyPointsRedeemed() > 0 && order.getCustomerUserId() != null) {
            loyaltyAccountService.restoreRedeemed(order.getCustomerUserId(), order.getLoyaltyPointsRedeemed(), order.getId().toString());
        }
    }

    /** Offers for these items at this branch (null: unknown, so only offers that run everywhere) and time. */
    OfferEngine.Result offers(List<OrderItemEntity> items, UUID branchId, Instant now) {
        if (items.isEmpty()) {
            return new OfferEngine.Result(BigDecimal.ZERO, List.of(), List.of());
        }
        List<MenuOfferEntity> running = menuOfferRepository.findActiveForPricing().stream()
                .filter(offer -> offer.isRunningAt(now, zone))
                .filter(offer -> offer.appliesToBranch(branchId))
                .toList();
        if (running.isEmpty()) {
            return new OfferEngine.Result(BigDecimal.ZERO, List.of(), List.of());
        }
        Map<UUID, String> names = new HashMap<>();
        List<OfferEngine.CartLine> lines = new java.util.ArrayList<>();
        for (OrderItemEntity item : items) {
            names.put(item.getMenuItem().getId(), item.getMenuItem().getName());
            lines.add(new OfferEngine.CartLine(item.getMenuItem().getId(), item.getPriceSnapshot(), item.getQuantity()));
        }
        java.util.Set<UUID> unnamed = new java.util.HashSet<>();
        running.forEach(offer -> offer.menuItemIds().stream().filter(id -> !names.containsKey(id)).forEach(unnamed::add));
        menuItemRepository.findAllById(unnamed).forEach(dish -> names.put(dish.getId(), dish.getName()));
        return OfferEngine.evaluate(lines, running, id -> names.getOrDefault(id, "item"));
    }

    private static UUID branchId(OrderEntity order) {
        return order.getBranch() == null ? null : order.getBranch().getId();
    }

    /** "Buy X get Y" on a number of units; see {@link OfferEngine#freeItems}. */
    static int freeItems(int purchased, int buyQty, int freeQty) {
        return OfferEngine.freeItems(purchased, buyQty, freeQty);
    }

    private PromoCodeRules.Context promoContext(OrderEntity order, List<OrderItemEntity> items, BigDecimal afterOffers,
                                                PromoCodeEntity promo, Instant now) {
        List<PromoCodeRules.Line> lines = items.stream()
                .map(item -> new PromoCodeRules.Line(
                        item.getMenuItem().getId(),
                        item.getMenuItem().getCategory() == null ? null : item.getMenuItem().getCategory().getId(),
                        item.getPriceSnapshot().multiply(BigDecimal.valueOf(item.getQuantity()))))
                .toList();
        long uses = promo.getPerCustomerLimit() == null ? 0
                : redemptionRepository.countActiveForCustomer(promo.getId(), order.getCustomerUserId(), order.getCustomerPhone());
        BigDecimal fee = order.getDeliveryFee().add(order.getDeliveryFeeWaived());
        return new PromoCodeRules.Context(afterOffers, lines, branchId(order), order.getChannel(), order.getType(), fee,
                order.getCustomerUserId(), order.getCustomerPhone(), uses, now);
    }

    private static void applyOutcome(OrderEntity order, String code, PromoCodeRules.Outcome outcome) {
        order.setPromoCode(code);
        order.setPromoDiscount(outcome.itemDiscount());
        if (outcome.deliveryFeeWaived().signum() > 0) {
            BigDecimal fee = order.getDeliveryFee().add(order.getDeliveryFeeWaived());
            order.setDeliveryFeeWaived(outcome.deliveryFeeWaived());
            order.setDeliveryFee(fee.subtract(outcome.deliveryFeeWaived()).max(BigDecimal.ZERO));
        }
    }
}
