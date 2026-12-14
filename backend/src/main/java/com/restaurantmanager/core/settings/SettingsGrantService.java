package com.restaurantmanager.core.settings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Administrators grant Settings permissions to staff (for example payroll settings to a finance officer). */
@Service
public class SettingsGrantService {
    private final SettingsAccessService accessService;
    private final SettingsPermissionRepository grants;
    private final UserRepository users;
    private final AuditService audit;
    private final ObjectMapper mapper;

    public SettingsGrantService(SettingsAccessService accessService, SettingsPermissionRepository grants, UserRepository users,
                                AuditService audit, ObjectMapper mapper) {
        this.accessService = accessService;
        this.grants = grants;
        this.users = users;
        this.audit = audit;
        this.mapper = mapper;
    }

    public record UserGrants(UUID userId, String name, String role, List<String> permissions) {
    }

    public record GrantsView(List<String> grantable, List<UserGrants> users) {
    }

    public record GrantRequest(@NotNull List<String> permissions) {
    }

    private SettingsAccessService.Access requireAdmin(UserPrincipal principal) {
        SettingsAccessService.Access a = accessService.access(principal);
        if (!a.admin()) throw new ApiException(403, "Only an administrator can manage settings access");
        return a;
    }

    @Transactional(readOnly = true)
    public GrantsView list(UserPrincipal principal) {
        requireAdmin(principal);
        Map<UUID, List<String>> byUser = new LinkedHashMap<>();
        for (SettingsPermissionEntity g : grants.findAllByOrderByUserIdAsc()) {
            byUser.computeIfAbsent(g.getUserId(), k -> new ArrayList<>()).add(g.getPermission());
        }
        List<UserGrants> list = new ArrayList<>();
        for (Map.Entry<UUID, List<String>> e : byUser.entrySet()) {
            users.findById(e.getKey()).ifPresent(u -> list.add(new UserGrants(u.getId(), u.getName(), u.getRole().name(),
                    e.getValue().stream().sorted().toList())));
        }
        list.sort(java.util.Comparator.comparing(UserGrants::name, String.CASE_INSENSITIVE_ORDER));
        return new GrantsView(List.copyOf(SettingsAccessService.grantable()), list);
    }

    @Transactional
    public UserGrants set(UserPrincipal principal, UUID userId, GrantRequest request) {
        SettingsAccessService.Access a = requireAdmin(principal);
        UserEntity user = users.findById(userId).orElseThrow(() -> new ApiException(404, "User not found"));
        if (user.getRole() == Role.CUSTOMER) throw new ApiException(400, "Customers cannot be given settings access");
        if (user.getRole() == Role.ADMIN) throw new ApiException(400, "Administrators already have every settings permission");
        Set<String> wanted = new TreeSet<>();
        for (String p : request.permissions()) {
            if (!SettingsAccessService.grantable().contains(p)) throw new ApiException(400, "Unknown permission " + p);
            wanted.add(p);
        }
        Set<String> before = new TreeSet<>();
        grants.findByUserId(userId).forEach(g -> before.add(g.getPermission()));
        grants.deleteByUserId(userId);
        grants.flush();
        for (String p : wanted) grants.save(new SettingsPermissionEntity(userId, p, a.userId()));
        if (!before.equals(wanted)) {
            try {
                audit.log(users.findById(a.userId()).orElse(null), AuditAction.SETTINGS_ACCESS_CHANGED, "user", userId,
                        mapper.writeValueAsString(Map.of("before", before, "after", wanted)), null);
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new IllegalStateException(ex);
            }
        }
        return new UserGrants(user.getId(), user.getName(), user.getRole().name(), List.copyOf(wanted));
    }
}
