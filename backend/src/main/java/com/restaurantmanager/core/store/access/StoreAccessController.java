package com.restaurantmanager.core.store.access;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.store.common.StoreAuditService;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/store")
public class StoreAccessController {
    private static final Set<Role> GRANTABLE = EnumSet.of(Role.MANAGER, Role.CASHIER, Role.RIDER, Role.CHEF, Role.STORE);

    private final StoreAccessService accessService;
    private final StoreUserPermissionRepository grantRepository;
    private final UserRepository userRepository;
    private final StoreAuditService audit;

    public StoreAccessController(StoreAccessService accessService, StoreUserPermissionRepository grantRepository,
                                 UserRepository userRepository, StoreAuditService audit) {
        this.accessService = accessService;
        this.grantRepository = grantRepository;
        this.userRepository = userRepository;
        this.audit = audit;
    }

    /** What the signed-in user may do in the store module; drives navigation and buttons in the web app. */
    @GetMapping("/me/access")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGER','CASHIER','RIDER','CHEF','STORE')")
    public MyAccess myAccess(@AuthenticationPrincipal UserPrincipal principal) {
        StoreAccessService.StoreAccess a = accessService.access(principal);
        return new MyAccess(a.userId(), a.userName(), a.role().name(),
                a.permissions().stream().map(StorePermission::code).collect(Collectors.toCollection(TreeSet::new)),
                a.allBranches(), a.branchIds(), a.departmentId(), a.departmentName(), a.staffNumber(), a.assignedStoreIds());
    }

    @GetMapping("/access/permissions")
    @PreAuthorize("hasRole('ADMIN')")
    public PermissionCatalogue permissions() {
        return new PermissionCatalogue(
                Arrays.stream(StorePermission.values()).map(p -> new PermissionView(p.code(), p.description(),
                        StorePermission.MANAGER_DEFAULTS.contains(p), StorePermission.STAFF_DEFAULTS.contains(p))).toList(),
                StorePermission.presets().entrySet().stream().map(e -> new Preset(e.getKey(),
                        e.getValue().stream().map(StorePermission::code).collect(Collectors.toCollection(TreeSet::new)))).toList());
    }

    @GetMapping("/access/grants")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public List<UserGrants> grants() {
        List<UserEntity> users = userRepository.findByRoleInAndActiveTrueOrderByNameAsc(GRANTABLE);
        Map<UUID, List<StoreUserPermissionEntity>> byUser = grantRepository.findByUserIdIn(users.stream().map(UserEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(StoreUserPermissionEntity::getUserId));
        return users.stream().map(u -> toGrants(u, byUser.getOrDefault(u.getId(), List.of()))).toList();
    }

    @PutMapping("/access/grants/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public UserGrants replaceGrants(@PathVariable UUID userId, @Valid @RequestBody GrantRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        UserEntity user = userRepository.findById(userId).orElseThrow(() -> new ApiException(404, "User not found"));
        if (!GRANTABLE.contains(user.getRole())) {
            throw new ApiException(400, user.getRole() == Role.ADMIN ? "Admins already hold every store permission"
                    : "Store permissions can only be granted to manager, cashier, rider, chef or store accounts");
        }
        Set<StorePermission> requested = EnumSet.noneOf(StorePermission.class);
        for (String code : request.permissions()) {
            requested.add(StorePermission.fromCode(code).orElseThrow(() -> new ApiException(400, "Unknown permission " + code)));
        }
        List<StoreUserPermissionEntity> existing = grantRepository.findByUserId(userId);
        Set<StorePermission> before = existing.stream().map(StoreUserPermissionEntity::getPermission)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(StorePermission.class)));
        grantRepository.deleteAll(existing.stream().filter(g -> !requested.contains(g.getPermission())).toList());
        requested.stream().filter(p -> !before.contains(p))
                .forEach(p -> grantRepository.save(new StoreUserPermissionEntity(userId, p, principal.userId())));
        grantRepository.flush();
        Set<String> added = requested.stream().filter(p -> !before.contains(p)).map(StorePermission::code).collect(Collectors.toCollection(TreeSet::new));
        Set<String> removed = before.stream().filter(p -> !requested.contains(p)).map(StorePermission::code).collect(Collectors.toCollection(TreeSet::new));
        if (!added.isEmpty() || !removed.isEmpty()) {
            audit.log(principal.userId(), AuditAction.STORE_PERMISSIONS_CHANGED, "User", userId, Map.of("added", added, "removed", removed));
        }
        return toGrants(user, grantRepository.findByUserId(userId));
    }

    private static UserGrants toGrants(UserEntity u, List<StoreUserPermissionEntity> grants) {
        BranchEntity branch = u.getBranch();
        return new UserGrants(u.getId(), u.getName(), u.getRole().name(), branch == null ? null : branch.getId(),
                branch == null ? null : branch.getName(),
                StoreAccessService.defaultsFor(u.getRole()).stream().map(StorePermission::code).collect(Collectors.toCollection(TreeSet::new)),
                grants.stream().map(g -> g.getPermission().code()).collect(Collectors.toCollection(TreeSet::new)));
    }

    public record MyAccess(UUID userId, String name, String role, Set<String> permissions, boolean allBranches,
                           Set<UUID> branchIds, UUID departmentId, String departmentName, String staffNumber,
                           Set<UUID> assignedStoreIds) {}

    public record PermissionView(String code, String description, boolean managerDefault, boolean staffDefault) {}

    public record Preset(String name, Set<String> permissions) {}

    public record PermissionCatalogue(List<PermissionView> permissions, List<Preset> presets) {}

    public record UserGrants(UUID userId, String name, String role, UUID branchId, String branchName,
                             Set<String> rolePermissions, Set<String> grantedPermissions) {}

    public record GrantRequest(@NotNull Set<String> permissions) {}
}
