package com.restaurantmanager.core.notification.center;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.access.HrAccessService;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Who must hear about an event, worked out from responsibilities and permissions, never from a role alone: the same
 * access rules the modules enforce ({@link HrAccessService}, {@link StoreAccessService}) decide who is a store approver
 * for a branch, who issues from a store, who handles HR for a branch. A person with several qualifying roles appears
 * once. Employees without a login account have no user id and are skipped; once an account is linked to their HR
 * record, {@link #employee(EmployeeEntity)} finds it.
 */
@Component
public class NotificationRecipients {
    private static final Set<Role> STAFF = EnumSet.complementOf(EnumSet.of(Role.CUSTOMER));

    private final UserRepository userRepository;
    private final HrAccessService hrAccess;
    private final StoreAccessService storeAccess;

    public NotificationRecipients(UserRepository userRepository, HrAccessService hrAccess, StoreAccessService storeAccess) {
        this.userRepository = userRepository;
        this.hrAccess = hrAccess;
        this.storeAccess = storeAccess;
    }

    /** The employee's own login, when they have one. */
    public static Set<UUID> employee(EmployeeEntity employee) {
        return employee == null || employee.getUserId() == null ? Set.of() : Set.of(employee.getUserId());
    }

    /** Staff who hold every listed HR permission and cover the branch ({@code null} branch: any HR scope). */
    @Transactional(readOnly = true)
    public Set<UUID> hr(UUID branchId, HrPermission... permissions) {
        return matching(user -> {
            var access = hrAccess.access(principal(user));
            for (HrPermission p : permissions) if (!access.has(p)) return false;
            return branchId == null || access.canSeeBranch(branchId);
        });
    }

    /** Staff who hold every listed store permission and cover the branch. */
    @Transactional(readOnly = true)
    public Set<UUID> store(UUID branchId, StorePermission... permissions) {
        return matching(user -> {
            if (user.getRole() == Role.HR) return false;
            var access = storeAccess.access(principal(user));
            for (StorePermission p : permissions) if (!access.has(p)) return false;
            return branchId == null || access.canSeeBranch(branchId);
        });
    }

    /** Staff who may work in this store with the listed permissions (branch, and their assigned stores if any). */
    @Transactional(readOnly = true)
    public Set<UUID> storeOperators(StoreEntity store, StorePermission... permissions) {
        return matching(user -> {
            if (user.getRole() == Role.HR) return false;
            var access = storeAccess.access(principal(user));
            for (StorePermission p : permissions) if (!access.has(p)) return false;
            return access.canOperate(store);
        });
    }

    /** Staff whose store access passes {@code test} (department, role, store assignment...). */
    @Transactional(readOnly = true)
    public Set<UUID> storeWhere(Predicate<StoreAccessService.StoreAccess> test) {
        return matching(user -> user.getRole() != Role.HR && test.test(storeAccess.access(principal(user))));
    }

    /**
     * Floor staff who serve a branch's tables (managers and cashiers of the branch, and those not tied to a branch).
     * Administrators are left out: they are not on the floor.
     */
    @Transactional(readOnly = true)
    public Set<UUID> floor(UUID branchId) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (UserEntity u : userRepository.findByRoleInAndActiveTrueOrderByNameAsc(List.of(Role.MANAGER, Role.CASHIER))) {
            if (branchId == null || u.getBranch() == null || branchId.equals(u.getBranch().getId())) {
                ids.add(u.getId());
            }
        }
        return ids;
    }

    /** Managers and administrators responsible for a branch: the branch's managers, plus every administrator. */
    @Transactional(readOnly = true)
    public Set<UUID> managers(UUID branchId) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (UserEntity u : userRepository.findByRoleInAndActiveTrueOrderByNameAsc(List.of(Role.ADMIN, Role.MANAGER))) {
            if (u.getRole() == Role.ADMIN || branchId == null || u.getBranch() == null || branchId.equals(u.getBranch().getId())) {
                ids.add(u.getId());
            }
        }
        return ids;
    }

    private Set<UUID> matching(Predicate<UserEntity> test) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (UserEntity u : userRepository.findByRoleInAndActiveTrueOrderByNameAsc(STAFF)) {
            if (test.test(u)) ids.add(u.getId());
        }
        return ids;
    }

    private static UserPrincipal principal(UserEntity user) {
        return new UserPrincipal(user.getId(), user.getRole(), user.getBranch() == null ? null : user.getBranch().getId());
    }
}
