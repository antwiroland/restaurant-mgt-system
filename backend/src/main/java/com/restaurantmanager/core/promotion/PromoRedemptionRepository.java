package com.restaurantmanager.core.promotion;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PromoRedemptionRepository extends JpaRepository<PromoRedemptionEntity, UUID> {
    Optional<PromoRedemptionEntity> findByOrderId(UUID orderId);

    /** Live uses of a code by one customer, matched by account or by phone (guests and POS orders). */
    @Query("""
            select count(r) from PromoRedemptionEntity r
            where r.promoCodeId = :promoId and r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.APPLIED
              and ((:userId is not null and r.customerUserId = :userId) or (:phone is not null and r.customerPhone = :phone))
            """)
    long countActiveForCustomer(@Param("promoId") UUID promoId, @Param("userId") UUID userId, @Param("phone") String phone);

    List<PromoRedemptionEntity> findByPromoCodeIdOrderByCreatedAtDesc(UUID promoCodeId, Pageable pageable);

    /** Per code totals between two instants: [promoId, applied uses, reversed uses, discount, delivery waived]. */
    @Query("""
            select r.promoCodeId,
                   sum(case when r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.APPLIED then 1 else 0 end),
                   sum(case when r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.REVERSED then 1 else 0 end),
                   coalesce(sum(case when r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.APPLIED then r.discountAmount else 0 end), 0),
                   coalesce(sum(case when r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.APPLIED then r.deliveryFeeWaived else 0 end), 0)
            from PromoRedemptionEntity r
            where r.createdAt >= :from and r.createdAt < :to
            group by r.promoCodeId
            """)
    List<Object[]> totalsByCode(@Param("from") Instant from, @Param("to") Instant to);

    /** All-time live uses and amounts per code, for the management list. */
    @Query("""
            select r.promoCodeId, count(r), coalesce(sum(r.discountAmount + r.deliveryFeeWaived), 0)
            from PromoRedemptionEntity r
            where r.status = com.restaurantmanager.core.promotion.PromoRedemptionEntity.Status.APPLIED
            group by r.promoCodeId
            """)
    List<Object[]> liveTotals();

}
