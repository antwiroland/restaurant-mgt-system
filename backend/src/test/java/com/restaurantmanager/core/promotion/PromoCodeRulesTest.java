package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromoCodeRulesTest {
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final UUID JOLLOF = UUID.randomUUID();
    private static final UUID DRINKS = UUID.randomUUID();
    private static final UUID SODA = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();

    @Test
    void percentageOnWholeOrderIsCappedByMaxDiscount() {
        PromoCodeEntity promo = promo(DiscountType.PERCENTAGE, "20");
        promo.setMaxDiscount(new BigDecimal("15"));
        var outcome = PromoCodeRules.evaluate(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0));
        assertThat(outcome.itemDiscount()).isEqualByComparingTo("15.00");
        assertThat(outcome.deliveryFeeWaived()).isEqualByComparingTo("0");
    }

    @Test
    void flatDiscountNeverExceedsTheAmount() {
        var outcome = PromoCodeRules.evaluate(promo(DiscountType.FLAT, "50"), ctx(new BigDecimal("30"), lines(), OrderType.PICKUP, null, 0));
        assertThat(outcome.itemDiscount()).isEqualByComparingTo("30.00");
    }

    @Test
    void itemScopedCodeOnlyDiscountsMatchingLines() {
        PromoCodeEntity promo = promo(DiscountType.PERCENTAGE, "50");
        promo.getCategoryIds().add(DRINKS);
        // 80 of jollof, 20 of soda (drinks): 50% of 20.
        var outcome = PromoCodeRules.evaluate(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0));
        assertThat(outcome.itemDiscount()).isEqualByComparingTo("10.00");

        PromoCodeEntity byDish = promo(DiscountType.FLAT, "100");
        byDish.getMenuItemIds().add(JOLLOF);
        assertThat(PromoCodeRules.evaluate(byDish, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0)).itemDiscount())
                .isEqualByComparingTo("80.00");
    }

    @Test
    void itemScopedCodeWithNoMatchingLineIsRejected() {
        PromoCodeEntity promo = promo(DiscountType.PERCENTAGE, "50");
        promo.getMenuItemIds().add(UUID.randomUUID());
        assertRejected(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "doesn't apply to any items");
    }

    @Test
    void freeDeliveryWaivesTheFeeAndOnlyForDelivery() {
        PromoCodeEntity promo = promo(DiscountType.FREE_DELIVERY, "0");
        var outcome = PromoCodeRules.evaluate(promo, ctx(new BigDecimal("100"), lines(), OrderType.DELIVERY, new BigDecimal("12.5"), 0));
        assertThat(outcome.itemDiscount()).isEqualByComparingTo("0");
        assertThat(outcome.deliveryFeeWaived()).isEqualByComparingTo("12.50");
        assertRejected(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "for delivery orders");
    }

    @Test
    void validityWindowAndUsageLimit() {
        PromoCodeEntity notYet = promo(DiscountType.FLAT, "5");
        notYet.setStartsAt(NOW.plusSeconds(60));
        assertRejected(notYet, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "not active yet");

        PromoCodeEntity expired = promo(DiscountType.FLAT, "5");
        expired.setExpiryDate(NOW);
        assertRejected(expired, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "expired");

        PromoCodeEntity usedUp = promo(DiscountType.FLAT, "5");
        usedUp.setUsageLimit(3);
        usedUp.setUsageCount(3);
        assertRejected(usedUp, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "usage limit");
    }

    @Test
    void channelAndBranchScopes() {
        PromoCodeEntity promo = promo(DiscountType.FLAT, "5");
        promo.setChannelSet(EnumSet.of(OrderChannel.WEB));
        UUID osu = UUID.randomUUID();
        promo.getBranchIds().add(osu);
        assertRejected(promo, new PromoCodeRules.Context(new BigDecimal("100"), lines(), osu, OrderChannel.MOBILE, OrderType.PICKUP,
                null, CUSTOMER, null, 0, NOW), "app orders");
        assertRejected(promo, new PromoCodeRules.Context(new BigDecimal("100"), lines(), UUID.randomUUID(), OrderChannel.WEB,
                OrderType.PICKUP, null, CUSTOMER, null, 0, NOW), "this branch");
        PromoCodeRules.check(promo, new PromoCodeRules.Context(new BigDecimal("100"), lines(), osu, OrderChannel.WEB,
                OrderType.PICKUP, null, CUSTOMER, null, 0, NOW));
    }

    @Test
    void perCustomerLimitNeedsAnIdentityAndCountsUses() {
        PromoCodeEntity promo = promo(DiscountType.FLAT, "5");
        promo.setPerCustomerLimit(1);
        assertRejected(promo, new PromoCodeRules.Context(new BigDecimal("100"), lines(), null, OrderChannel.POS, OrderType.PICKUP,
                null, null, null, 0, NOW), "add a phone number");
        assertRejected(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 1), "already used");
        PromoCodeRules.check(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0));
        // Staff checking a code before the customer is known: left to order creation.
        PromoCodeRules.check(promo, new PromoCodeRules.Context(new BigDecimal("100"), null, null, OrderChannel.POS,
                null, null, null, null, 0, NOW, true));
    }

    @Test
    void customerSpecificCodes() {
        PromoCodeEntity promo = promo(DiscountType.FLAT, "5");
        promo.setCustomerSpecific(true);
        promo.getCustomerUserIds().add(CUSTOMER);
        PromoCodeRules.check(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0));
        assertRejected(promo, new PromoCodeRules.Context(new BigDecimal("100"), lines(), null, OrderChannel.WEB, OrderType.PICKUP,
                null, UUID.randomUUID(), null, 0, NOW), "not available for your account");
    }

    @Test
    void minimumOrderAmount() {
        PromoCodeEntity promo = promo(DiscountType.FLAT, "5");
        promo.setMinOrderAmount(new BigDecimal("150"));
        assertRejected(promo, ctx(new BigDecimal("100"), lines(), OrderType.PICKUP, null, 0), "Minimum order amount");
    }

    private static void assertRejected(PromoCodeEntity promo, PromoCodeRules.Context ctx, String message) {
        assertThatThrownBy(() -> PromoCodeRules.evaluate(promo, ctx))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining(message);
    }

    private static PromoCodeRules.Context ctx(BigDecimal amount, List<PromoCodeRules.Line> lines, OrderType type, BigDecimal fee, long uses) {
        return new PromoCodeRules.Context(amount, lines, null, OrderChannel.WEB, type, fee, CUSTOMER, "+233240000001", uses, NOW);
    }

    private static List<PromoCodeRules.Line> lines() {
        return List.of(new PromoCodeRules.Line(JOLLOF, UUID.randomUUID(), new BigDecimal("80")),
                new PromoCodeRules.Line(SODA, DRINKS, new BigDecimal("20")));
    }

    private static PromoCodeEntity promo(DiscountType type, String value) {
        PromoCodeEntity promo = new PromoCodeEntity();
        promo.setCode("TEST");
        promo.setDiscountType(type);
        promo.setDiscountValue(new BigDecimal(value));
        promo.setMinOrderAmount(BigDecimal.ZERO);
        promo.setActive(true);
        return promo;
    }
}
