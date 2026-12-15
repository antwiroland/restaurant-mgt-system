package com.restaurantmanager.core.promotion;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.order.OrderChannel;
import com.restaurantmanager.core.order.OrderType;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Service
public class PromotionService {
    private final PromoCodeRepository promoCodeRepository;
    private final PromoRedemptionRepository redemptionRepository;
    private final UserRepository userRepository;
    private final BuyXGetYOfferService offerService = new BuyXGetYOfferService();

    public PromotionService(PromoCodeRepository promoCodeRepository,
                            PromoRedemptionRepository redemptionRepository,
                            UserRepository userRepository) {
        this.promoCodeRepository = promoCodeRepository;
        this.redemptionRepository = redemptionRepository;
        this.userRepository = userRepository;
    }

    /**
     * Checks a code against everything known before checkout (who, which channel, order type, branch, amount).
     * Item scope can only be checked against a cart, so the order quote and order creation remain the authority.
     */
    @Transactional(readOnly = true)
    public PromoCodeEntity validatePromo(String code, BigDecimal subtotal, UserPrincipal principal, OrderChannel channel,
                                         OrderType type, UUID branchId, Instant now) {
        PromoCodeEntity promo = promoCodeRepository.findByCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new ApiException(404, "Promo code not found"));
        UUID userId = null;
        String phone = null;
        if (principal != null && principal.role() == Role.CUSTOMER) {
            userId = principal.userId();
            phone = userRepository.findById(userId).map(u -> PhoneNormalizer.canonical(u.getPhone())).orElse(null);
        }
        long uses = promo.getPerCustomerLimit() == null || (userId == null && phone == null) ? 0
                : redemptionRepository.countActiveForCustomer(promo.getId(), userId, phone);
        boolean staffCheck = principal != null && principal.role() != Role.CUSTOMER;
        PromoCodeRules.check(promo, new PromoCodeRules.Context(subtotal, null, branchId, channel, type, null,
                userId, phone, uses, now, staffCheck));
        return promo;
    }

    public int freeItemsFor(int purchasedQuantity, int buyQty, int getQty) {
        return offerService.freeItemsFor(purchasedQuantity, buyQty, getQty);
    }
}
