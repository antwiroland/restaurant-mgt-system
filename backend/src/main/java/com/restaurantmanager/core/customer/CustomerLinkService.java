package com.restaurantmanager.core.customer;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.PhoneNormalizer;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.user.UserEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Attaches guest orders and reservations to the customer account that owns the phone they were placed with.
 *
 * <p>Security rule: records are only attached to an account whose phone has been <em>proven</em> by an SMS code
 * ({@code phone_verified_at} set). Typing someone else's number at checkout never reveals their history: the
 * typist does not get the account, and the real owner only sees records made with their own number.
 */
@Service
public class CustomerLinkService {
    @PersistenceContext
    private EntityManager entityManager;

    private final AuditService auditService;

    public CustomerLinkService(AuditService auditService) {
        this.auditService = auditService;
    }

    public record LinkResult(int orders, int reservations) {
        public static final LinkResult NONE = new LinkResult(0, 0);

        public boolean any() {
            return orders > 0 || reservations > 0;
        }
    }

    @Transactional
    public LinkResult claimGuestRecords(UserEntity user) {
        if (user == null || user.getRole() != Role.CUSTOMER || user.getPhoneVerifiedAt() == null) {
            return LinkResult.NONE;
        }
        String phone = PhoneNormalizer.tryNormalize(user.getPhone()).orElse(null);
        if (phone == null) {
            return LinkResult.NONE;
        }
        int orders = entityManager.createQuery("""
                        update OrderEntity o set o.customerUserId = :userId
                        where o.customerUserId is null and o.customerPhone = :phone""")
                .setParameter("userId", user.getId())
                .setParameter("phone", phone)
                .executeUpdate();
        int reservations = entityManager.createQuery("""
                        update ReservationEntity r set r.customerUserId = :userId
                        where r.customerUserId is null and r.customerPhone = :phone""")
                .setParameter("userId", user.getId())
                .setParameter("phone", phone)
                .executeUpdate();
        LinkResult result = new LinkResult(orders, reservations);
        if (result.any()) {
            auditService.log(user, AuditAction.CUSTOMER_RECORDS_LINKED, "User", user.getId(),
                    "{\"orders\":%d,\"reservations\":%d}".formatted(orders, reservations), null);
        }
        return result;
    }
}
