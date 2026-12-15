package com.restaurantmanager.core.store.access;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.location.StoreEntity;
import com.restaurantmanager.core.store.location.StoreRepository;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Decides what a signed-in user may do in the store module and which stock they may see. Every store endpoint goes
 * through here; the web app's menus only mirror it.
 *
 * <p>Branches: an admin, anyone granted {@link StorePermission#BRANCH_ALL}, and staff accounts without a branch (a
 * restaurant without branches) see every branch; everyone else sees only their own branch's stores.
 *
 * <p>Stores: a user who is the storekeeper or manager of any store may operate (issue, receive returns, adjust) only
 * the stores they are assigned to; users not assigned to a store operate any store in their branches.
 *
 * <p>Departments: the requesting department of a user is the department on their employee record.
 */
@Service
public class StoreAccessService {
    private final StoreUserPermissionRepository grantRepository;
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final StoreRepository storeRepository;

    public StoreAccessService(StoreUserPermissionRepository grantRepository, UserRepository userRepository,
                              EmployeeRepository employeeRepository, StoreRepository storeRepository) {
        this.grantRepository = grantRepository;
        this.userRepository = userRepository;
        this.employeeRepository = employeeRepository;
        this.storeRepository = storeRepository;
    }

    @Transactional(readOnly = true)
    public StoreAccess access(UserPrincipal principal) {
        if (principal == null) {
            throw new ApiException(401, "Unauthorized");
        }
        UserEntity user = userRepository.findById(principal.userId())
                .filter(UserEntity::isActive)
                .orElseThrow(() -> new ApiException(401, "Unauthorized"));
        Role role = user.getRole();
        Set<StorePermission> permissions = EnumSet.noneOf(StorePermission.class);
        permissions.addAll(defaultsFor(role));
        if (role != Role.CUSTOMER && role != Role.HR && role != Role.ADMIN) {
            grantRepository.findByUserId(user.getId()).forEach(g -> permissions.add(g.getPermission()));
        }
        UUID branchId = user.getBranch() == null ? null : user.getBranch().getId();
        boolean allBranches = role == Role.ADMIN || permissions.contains(StorePermission.BRANCH_ALL)
                || (branchId == null && role != Role.CUSTOMER);
        Set<UUID> branches = branchId == null ? Set.of() : Set.of(branchId);

        EmployeeEntity employee = employeeRepository.findByUserId(user.getId()).orElse(null);
        UUID departmentId = employee == null || employee.getDepartment() == null ? null : employee.getDepartment().getId();
        String departmentName = employee == null || employee.getDepartment() == null ? null : employee.getDepartment().getName();
        Set<UUID> assigned = role == Role.ADMIN ? Set.of() : new HashSet<>(storeRepository.assignedTo(user.getId()));

        return new StoreAccess(user.getId(), user.getName(), role, Collections.unmodifiableSet(permissions), allBranches,
                branches, departmentId, departmentName, employee == null ? null : employee.getEmployeeNumber(),
                Collections.unmodifiableSet(assigned));
    }

    /** Loads access and fails with 403 unless the user holds every listed permission. */
    @Transactional(readOnly = true)
    public StoreAccess require(UserPrincipal principal, StorePermission... required) {
        StoreAccess access = access(principal);
        for (StorePermission permission : required) {
            access.require(permission);
        }
        return access;
    }

    /** Loads access and fails with 403 unless the user holds at least one listed permission. */
    @Transactional(readOnly = true)
    public StoreAccess requireAny(UserPrincipal principal, StorePermission... anyOf) {
        StoreAccess access = access(principal);
        for (StorePermission permission : anyOf) {
            if (access.has(permission)) {
                return access;
            }
        }
        throw new ApiException(403, "You do not have permission to do this");
    }

    public static Set<StorePermission> defaultsFor(Role role) {
        return switch (role) {
            case ADMIN -> EnumSet.allOf(StorePermission.class);
            case MANAGER -> EnumSet.copyOf(StorePermission.MANAGER_DEFAULTS);
            case CASHIER, RIDER, CHEF -> EnumSet.copyOf(StorePermission.STAFF_DEFAULTS);
            case STORE -> EnumSet.copyOf(StorePermission.STORE_ROLE_DEFAULTS);
            default -> EnumSet.noneOf(StorePermission.class);
        };
    }

    public record StoreAccess(UUID userId, String userName, Role role, Set<StorePermission> permissions,
                              boolean allBranches, Set<UUID> branchIds, UUID departmentId, String departmentName,
                              String staffNumber, Set<UUID> assignedStoreIds) {
        public boolean has(StorePermission permission) {
            return permissions.contains(permission);
        }

        public void require(StorePermission permission) {
            if (!has(permission)) {
                throw new ApiException(403, "You do not have permission to do this");
            }
        }

        public boolean canSeeBranch(UUID branchId) {
            return allBranches || (branchId != null && branchIds.contains(branchId));
        }

        public void assertBranch(UUID branchId) {
            if (!canSeeBranch(branchId)) {
                throw new ApiException(403, "You do not have access to this branch");
            }
        }

        /** Branch filter for queries, or null when every branch is visible. */
        public Set<UUID> branchFilter() {
            return allBranches ? null : branchIds;
        }

        public boolean canSeeStore(StoreEntity store) {
            return canSeeBranch(store.getBranchId());
        }

        /** Issue, receive returns, record stock: the store's branch, and the user's own stores if they have any. */
        public boolean canOperate(StoreEntity store) {
            return canSeeStore(store) && (role == Role.ADMIN || assignedStoreIds.isEmpty() || assignedStoreIds.contains(store.getId()));
        }

        public void assertOperate(StoreEntity store) {
            if (!canSeeStore(store)) {
                throw new ApiException(403, "You do not have access to this store's branch");
            }
            if (!canOperate(store)) {
                throw new ApiException(403, "You can only work in the stores you are assigned to");
            }
        }

        public boolean isSelf(UUID userId) {
            return Objects.equals(this.userId, userId);
        }
    }
}
