package com.restaurantmanager.core.kitchen;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Who may do what in the kitchen: role defaults plus per-user grants. Every kitchen endpoint asks this service, so the
 * kitchen display, ticket updates, kitchen stock and kitchen receiving are refused at the API, not only hidden.
 * <ul>
 *   <li>Administrators, managers and chefs: every kitchen permission.</li>
 *   <li>Cashiers: none, unless an administrator grants one. Riders and HR officers: none.</li>
 *   <li>Customers: never.</li>
 * </ul>
 */
@Service
public class KitchenAccessService {
    private final KitchenUserPermissionRepository grantRepository;
    private final UserRepository userRepository;

    public KitchenAccessService(KitchenUserPermissionRepository grantRepository, UserRepository userRepository) {
        this.grantRepository = grantRepository;
        this.userRepository = userRepository;
    }

    public static Set<KitchenPermission> defaultsFor(Role role) {
        return switch (role) {
            case ADMIN -> EnumSet.allOf(KitchenPermission.class);
            case MANAGER -> EnumSet.copyOf(KitchenPermission.MANAGER_DEFAULTS);
            case CHEF -> EnumSet.copyOf(KitchenPermission.CHEF_DEFAULTS);
            default -> EnumSet.noneOf(KitchenPermission.class);
        };
    }

    /**
     * Who an administrator may grant kitchen permissions to: cashiers (floor staff who also help in a small kitchen).
     * Admins, managers and chefs hold them all by role; riders and HR officers stay out of operations.
     */
    public static final Set<Role> GRANTABLE = EnumSet.of(Role.CASHIER);

    @Transactional(readOnly = true)
    public KitchenAccess access(UserPrincipal principal) {
        if (principal == null) {
            return new KitchenAccess(null, null, EnumSet.noneOf(KitchenPermission.class));
        }
        return new KitchenAccess(principal.userId(), principal.role(), permissionsOf(principal.userId(), principal.role()));
    }

    /** The permissions of any user (e.g. the recipient named on a waybill), read from their current account. */
    @Transactional(readOnly = true)
    public Set<KitchenPermission> permissionsOf(UUID userId) {
        return userRepository.findById(userId)
                .filter(u -> u.isActive())
                .map(u -> permissionsOf(u.getId(), u.getRole()))
                .orElse(EnumSet.noneOf(KitchenPermission.class));
    }

    private Set<KitchenPermission> permissionsOf(UUID userId, Role role) {
        if (role == null || role == Role.CUSTOMER) {
            return EnumSet.noneOf(KitchenPermission.class);
        }
        Set<KitchenPermission> permissions = defaultsFor(role);
        if (GRANTABLE.contains(role)) {
            grantRepository.findByUserId(userId).forEach(g -> permissions.add(g.getPermission()));
        }
        return permissions;
    }

    /** The access, if the user holds at least one of the permissions; 403 otherwise. */
    public KitchenAccess require(UserPrincipal principal, KitchenPermission... anyOf) {
        KitchenAccess access = access(principal);
        access.requireAny(anyOf);
        return access;
    }

    public record KitchenAccess(UUID userId, Role role, Set<KitchenPermission> permissions) {
        public boolean has(KitchenPermission permission) {
            return permissions.contains(permission);
        }

        public void requireAny(KitchenPermission... anyOf) {
            for (KitchenPermission p : anyOf) {
                if (permissions.contains(p)) {
                    return;
                }
            }
            throw new ApiException(403, "This is for kitchen staff only");
        }
    }
}
