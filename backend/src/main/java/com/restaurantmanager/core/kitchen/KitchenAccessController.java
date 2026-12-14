package com.restaurantmanager.core.kitchen;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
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
@RequestMapping("/kitchen")
public class KitchenAccessController {
    private final KitchenAccessService accessService;
    private final KitchenUserPermissionRepository grantRepository;
    private final UserRepository userRepository;
    private final StoreAuditService audit;

    public KitchenAccessController(KitchenAccessService accessService, KitchenUserPermissionRepository grantRepository,
                                   UserRepository userRepository, StoreAuditService audit) {
        this.accessService = accessService;
        this.grantRepository = grantRepository;
        this.userRepository = userRepository;
        this.audit = audit;
    }

    /** What the signed-in user may do in the kitchen; drives navigation and buttons in the web app. */
    @GetMapping("/me/access")
    @PreAuthorize("isAuthenticated()")
    public MyAccess myAccess(@AuthenticationPrincipal UserPrincipal principal) {
        KitchenAccessService.KitchenAccess a = accessService.access(principal);
        return new MyAccess(a.role() == null ? null : a.role().name(), codes(a.permissions()));
    }

    @GetMapping("/access/permissions")
    @PreAuthorize("hasRole('ADMIN')")
    public List<PermissionView> permissions() {
        return Arrays.stream(KitchenPermission.values())
                .map(p -> new PermissionView(p.code(), p.description(), KitchenPermission.CHEF_DEFAULTS.contains(p),
                        KitchenPermission.MANAGER_DEFAULTS.contains(p)))
                .toList();
    }

    /** Staff accounts that do not hold the kitchen by role, with what has been granted to each. */
    @GetMapping("/access/grants")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public List<UserGrants> grants() {
        List<UserEntity> users = userRepository.findByRoleInAndActiveTrueOrderByNameAsc(KitchenAccessService.GRANTABLE);
        Map<UUID, List<KitchenUserPermissionEntity>> byUser = grantRepository.findByUserIdIn(users.stream().map(UserEntity::getId).toList())
                .stream().collect(Collectors.groupingBy(KitchenUserPermissionEntity::getUserId));
        return users.stream().map(u -> toGrants(u, byUser.getOrDefault(u.getId(), List.of()))).toList();
    }

    @PutMapping("/access/grants/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public UserGrants replaceGrants(@PathVariable UUID userId, @Valid @RequestBody GrantRequest request,
                                    @AuthenticationPrincipal UserPrincipal principal) {
        UserEntity user = userRepository.findById(userId).orElseThrow(() -> new ApiException(404, "User not found"));
        if (!KitchenAccessService.GRANTABLE.contains(user.getRole())) {
            throw new ApiException(400, switch (user.getRole()) {
                case ADMIN, MANAGER, CHEF -> "This account already holds every kitchen permission through its role";
                default -> "Kitchen permissions can only be granted to cashier accounts";
            });
        }
        Set<KitchenPermission> requested = EnumSet.noneOf(KitchenPermission.class);
        for (String code : request.permissions()) {
            requested.add(KitchenPermission.fromCode(code).orElseThrow(() -> new ApiException(400, "Unknown permission " + code)));
        }
        List<KitchenUserPermissionEntity> existing = grantRepository.findByUserId(userId);
        Set<KitchenPermission> before = existing.stream().map(KitchenUserPermissionEntity::getPermission)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(KitchenPermission.class)));
        grantRepository.deleteAll(existing.stream().filter(g -> !requested.contains(g.getPermission())).toList());
        requested.stream().filter(p -> !before.contains(p))
                .forEach(p -> grantRepository.save(new KitchenUserPermissionEntity(userId, p, principal.userId())));
        grantRepository.flush();
        Set<String> added = codes(requested.stream().filter(p -> !before.contains(p)).toList());
        Set<String> removed = codes(before.stream().filter(p -> !requested.contains(p)).toList());
        if (!added.isEmpty() || !removed.isEmpty()) {
            audit.log(principal.userId(), AuditAction.KITCHEN_PERMISSIONS_CHANGED, "User", userId, Map.of("added", added, "removed", removed));
        }
        return toGrants(user, grantRepository.findByUserId(userId));
    }

    private static UserGrants toGrants(UserEntity u, List<KitchenUserPermissionEntity> grants) {
        BranchEntity branch = u.getBranch();
        return new UserGrants(u.getId(), u.getName(), u.getRole().name(), branch == null ? null : branch.getName(),
                codes(grants.stream().map(KitchenUserPermissionEntity::getPermission).toList()));
    }

    private static Set<String> codes(java.util.Collection<KitchenPermission> permissions) {
        return permissions.stream().map(KitchenPermission::code).collect(Collectors.toCollection(TreeSet::new));
    }

    public record MyAccess(String role, Set<String> permissions) {}

    public record PermissionView(String code, String description, boolean chefDefault, boolean managerDefault) {}

    public record UserGrants(UUID userId, String name, String role, String branchName, Set<String> grantedPermissions) {}

    public record GrantRequest(@NotNull Set<String> permissions) {}
}
