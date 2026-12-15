package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.access.HrAccessService;
import com.restaurantmanager.core.hr.access.HrPermission;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.access.StoreAccessService;
import com.restaurantmanager.core.store.access.StorePermission;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Who may view and change each Settings section. Viewing and changing are separate.
 * <ul>
 *   <li>Administrators: every section.</li>
 *   <li>Managers: view General, Orders, Tables, Loyalty and Inventory (the restaurant profile stays admin-only, as before).</li>
 *   <li>HR settings managers ({@code hr.settings.manage}): HR. Payroll approvers/finalisers: view Payroll.</li>
 *   <li>Store settings managers ({@code store.settings.manage}): Inventory.</li>
 *   <li>Anyone else only through a grant ({@code settings.<section>.view|manage}) given by an administrator.</li>
 * </ul>
 * Orders and Tables have branch overrides: the organisation values need an administrator; other editors change only
 * their own branch's override.
 */
@Service
public class SettingsAccessService {
    public static final Set<SettingsSection> BRANCH_SECTIONS = Set.of(SettingsSection.ORDERS, SettingsSection.TABLES);

    private final SettingsPermissionRepository grants;
    private final UserRepository users;
    private final HrAccessService hrAccess;
    private final StoreAccessService storeAccess;

    public SettingsAccessService(SettingsPermissionRepository grants, UserRepository users, HrAccessService hrAccess,
                                 StoreAccessService storeAccess) {
        this.grants = grants;
        this.users = users;
        this.hrAccess = hrAccess;
        this.storeAccess = storeAccess;
    }

    public enum Level { NONE, VIEW, MANAGE }

    /** What the user can do in each section, plus their branch (for branch overrides). */
    public record Access(UUID userId, Role role, UUID branchId, Map<SettingsSection, Level> levels) {
        public boolean admin() { return role == Role.ADMIN; }
        public boolean canView(SettingsSection s) { return levels.getOrDefault(s, Level.NONE) != Level.NONE; }
        public boolean canManage(SettingsSection s) { return levels.getOrDefault(s, Level.NONE) == Level.MANAGE; }

        public void requireView(SettingsSection s) {
            if (!canView(s)) throw new ApiException(403, "You do not have access to " + s.label() + " settings");
        }

        public void requireManage(SettingsSection s) {
            if (!canManage(s)) throw new ApiException(403, "You cannot change " + s.label() + " settings");
        }

        /** Branch overrides: organisation values need an administrator; others change only their own branch. */
        public void requireManageScope(SettingsSection s, UUID branchId) {
            requireManage(s);
            if (admin()) return;
            if (branchId == null) throw new ApiException(403, "Only an administrator can change the organisation-wide " + s.label() + " settings");
            if (!branchId.equals(this.branchId)) throw new ApiException(403, "You can only change settings for your own branch");
        }
    }

    @Transactional(readOnly = true)
    public Access access(UserPrincipal principal) {
        if (principal == null) throw new ApiException(401, "Unauthorized");
        UserEntity user = users.findById(principal.userId()).filter(UserEntity::isActive)
                .orElseThrow(() -> new ApiException(401, "Unauthorized"));
        Role role = user.getRole();
        UUID branchId = user.getBranch() == null ? null : user.getBranch().getId();
        Map<SettingsSection, Level> levels = new EnumMap<>(SettingsSection.class);
        if (role == Role.CUSTOMER) return new Access(user.getId(), role, branchId, levels);
        if (role == Role.ADMIN) {
            for (SettingsSection s : SettingsSection.values()) levels.put(s, Level.MANAGE);
            return new Access(user.getId(), role, branchId, levels);
        }
        if (role == Role.MANAGER) {
            for (SettingsSection s : Set.of(SettingsSection.GENERAL, SettingsSection.ORDERS, SettingsSection.TABLES, SettingsSection.LOYALTY, SettingsSection.INVENTORY)) {
                levels.put(s, Level.VIEW);
            }
            // Managers decide how requisitions are approved (and the other store rules), as do administrators.
            levels.put(SettingsSection.STORE, Level.MANAGE);
        }
        var hr = hrAccess.access(principal);
        if (hr.has(HrPermission.SETTINGS_MANAGE)) raise(levels, SettingsSection.HR, Level.MANAGE);
        if (hr.has(HrPermission.PAYROLL_APPROVE) || hr.has(HrPermission.PAYROLL_FINALIZE)) raise(levels, SettingsSection.PAYROLL, Level.VIEW);
        var store = storeAccess.access(principal);
        if (store.has(StorePermission.SETTINGS_MANAGE)) {
            raise(levels, SettingsSection.INVENTORY, Level.MANAGE);
            raise(levels, SettingsSection.STORE, Level.MANAGE);
        } else if (store.has(StorePermission.VIEW)) {
            raise(levels, SettingsSection.STORE, Level.VIEW);
        }
        for (SettingsPermissionEntity g : grants.findByUserId(user.getId())) {
            for (SettingsSection s : SettingsSection.values()) {
                if (g.getPermission().equals(s.managePermission())) raise(levels, s, Level.MANAGE);
                else if (g.getPermission().equals(s.viewPermission())) raise(levels, s, Level.VIEW);
            }
        }
        return new Access(user.getId(), role, branchId, levels);
    }

    private static void raise(Map<SettingsSection, Level> levels, SettingsSection s, Level level) {
        if (levels.getOrDefault(s, Level.NONE).ordinal() < level.ordinal()) levels.put(s, level);
    }

    /** Every grantable permission. */
    public static Set<String> grantable() {
        return java.util.Arrays.stream(SettingsSection.values())
                .flatMap(s -> java.util.stream.Stream.of(s.viewPermission(), s.managePermission()))
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
