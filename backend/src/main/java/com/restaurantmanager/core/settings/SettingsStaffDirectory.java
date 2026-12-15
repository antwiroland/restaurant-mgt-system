package com.restaurantmanager.core.settings;

import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.common.PageResponse;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.UserEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The staff list on Settings → Access: searched and filtered in the database, one page at a time, so large teams are
 * never loaded whole into the browser. A staff member is a user account that is not a customer or an administrator
 * (administrators already have every settings permission); their HR employee record, when linked, adds the employee
 * number, first and last name and department.
 *
 * <p>Search matches the account name, the employee's first, middle and last name, employee number, account and
 * employee e-mail, and phone numbers. Sign-in uses the phone number or e-mail address, so those two are the
 * "username". Phone search ignores spaces and accepts a local number (0244…) for a stored +233244… number.
 */
@Service
public class SettingsStaffDirectory {
    /** Roles that can be given settings access. */
    static final List<Role> STAFF_ROLES = Arrays.stream(Role.values())
            .filter(r -> r != Role.ADMIN && r != Role.CUSTOMER).toList();

    private final EntityManager em;
    private final SettingsAccessService accessService;
    private final SettingsPermissionRepository grants;

    public SettingsStaffDirectory(EntityManager em, SettingsAccessService accessService, SettingsPermissionRepository grants) {
        this.em = em;
        this.accessService = accessService;
        this.grants = grants;
    }

    public enum AccountStatus { ACTIVE, INACTIVE }

    public enum AccessStatus { GRANTED, NONE }

    public record Filters(String q, Role role, AccountStatus status, UUID departmentId, AccessStatus access) {
    }

    public record StaffRow(UUID userId, String name, String firstName, String lastName, String employeeNumber,
                           String email, String phone, String role, boolean active, UUID departmentId,
                           String departmentName, List<String> permissions) {
    }

    public record Option(String value, String label) {
    }

    public record StaffPage(List<StaffRow> items, int page, int size, long total, List<Option> roles,
                            List<Option> departments) {
    }

    @Transactional(readOnly = true)
    public StaffPage search(UserPrincipal principal, Filters filters, int page, int size) {
        if (!accessService.access(principal).admin()) {
            throw new ApiException(403, "Only an administrator can manage settings access");
        }
        int safePage = Math.max(page, 0);
        int safeSize = Math.max(1, Math.min(size, 100));
        if (filters.role() != null && !STAFF_ROLES.contains(filters.role())) {
            throw new ApiException(400, "Choose a staff role");
        }

        Map<String, Object> params = new HashMap<>();
        String where = where(filters, params);
        String from = " from UserEntity u left join EmployeeEntity e on e.userId = u.id left join e.department d ";

        TypedQuery<Long> count = em.createQuery("select count(u)" + from + where, Long.class);
        params.forEach(count::setParameter);
        long total = count.getSingleResult();

        TypedQuery<Object[]> query = em.createQuery("select u, e, d" + from + where
                + " order by lower(u.name), u.id", Object[].class);
        params.forEach(query::setParameter);
        query.setFirstResult(safePage * safeSize);
        query.setMaxResults(safeSize);
        List<Object[]> rows = query.getResultList();

        List<UUID> ids = rows.stream().map(r -> ((UserEntity) r[0]).getId()).toList();
        Map<UUID, List<String>> byUser = new HashMap<>();
        if (!ids.isEmpty()) {
            for (SettingsPermissionEntity g : grants.findByUserIdIn(ids)) {
                byUser.computeIfAbsent(g.getUserId(), k -> new ArrayList<>()).add(g.getPermission());
            }
        }
        List<StaffRow> items = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            UserEntity u = (UserEntity) r[0];
            EmployeeEntity e = (EmployeeEntity) r[1];
            DepartmentEntity d = (DepartmentEntity) r[2];
            items.add(new StaffRow(u.getId(), u.getName(), e == null ? null : e.getFirstName(), e == null ? null : e.getLastName(),
                    e == null ? null : e.getEmployeeNumber(), u.getEmail(), u.getPhone(), u.getRole().name(), u.isActive(),
                    d == null ? null : d.getId(), d == null ? null : d.getName(),
                    byUser.getOrDefault(u.getId(), List.of()).stream().sorted().toList()));
        }
        return new StaffPage(items, safePage, safeSize, total, roleOptions(), departmentOptions());
    }

    private static String where(Filters f, Map<String, Object> params) {
        StringBuilder w = new StringBuilder(" where u.role in :staffRoles");
        params.put("staffRoles", STAFF_ROLES);
        String q = f.q() == null ? "" : f.q().trim();
        if (!q.isEmpty()) {
            String like = "%" + escape(q.toLowerCase(Locale.ROOT)) + "%";
            params.put("like", like);
            w.append(" and (lower(u.name) like :like escape '!'")
                    .append(" or lower(coalesce(u.email, '')) like :like escape '!'")
                    .append(" or lower(coalesce(e.firstName, '')) like :like escape '!'")
                    .append(" or lower(coalesce(e.middleName, '')) like :like escape '!'")
                    .append(" or lower(coalesce(e.lastName, '')) like :like escape '!'")
                    .append(" or lower(concat(coalesce(e.firstName, ''), ' ', coalesce(e.lastName, ''))) like :like escape '!'")
                    .append(" or lower(coalesce(e.employeeNumber, '')) like :like escape '!'")
                    .append(" or lower(coalesce(e.email, '')) like :like escape '!'");
            String digits = phoneDigits(q);
            if (digits != null) {
                params.put("phone", "%" + digits + "%");
                w.append(" or u.phone like :phone or coalesce(e.phone, '') like :phone");
            }
            w.append(")");
        }
        if (f.role() != null) {
            w.append(" and u.role = :role");
            params.put("role", f.role());
        }
        if (f.status() != null) {
            w.append(" and u.active = :active");
            params.put("active", f.status() == AccountStatus.ACTIVE);
        }
        if (f.departmentId() != null) {
            w.append(" and d.id = :departmentId");
            params.put("departmentId", f.departmentId());
        }
        if (f.access() != null) {
            w.append(f.access() == AccessStatus.GRANTED ? " and exists" : " and not exists")
                    .append(" (select 1 from SettingsPermissionEntity g where g.userId = u.id)");
        }
        return w.toString();
    }

    /**
     * The digits to look for in stored phone numbers, when the search looks like (part of) a phone number: at least
     * three digits and nothing but digits, spaces, dashes, brackets and a leading +. A local number's leading 0 is
     * dropped so 0244 finds +233244….
     */
    static String phoneDigits(String q) {
        if (!q.matches("[+]?[0-9 ()-]+")) return null;
        String digits = q.replaceAll("[^0-9]", "");
        if (digits.length() < 3) return null;
        if (digits.startsWith("0")) digits = digits.substring(1);
        return digits;
    }

    private static String escape(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static List<Option> roleOptions() {
        return STAFF_ROLES.stream()
                .map(r -> new Option(r.name(), r.name().charAt(0) + r.name().substring(1).toLowerCase(Locale.ROOT).replace('_', ' ')))
                .toList();
    }

    private List<Option> departmentOptions() {
        Map<UUID, String> unique = new LinkedHashMap<>();
        for (DepartmentEntity d : em.createQuery("select d from DepartmentEntity d order by lower(d.name)", DepartmentEntity.class)
                .getResultList()) {
            unique.putIfAbsent(d.getId(), d.getName());
        }
        return unique.entrySet().stream().map(e -> new Option(e.getKey().toString(), e.getValue())).toList();
    }
}
