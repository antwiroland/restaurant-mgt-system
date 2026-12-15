package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.store.access.StoreAccessService.StoreAccess;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Departments and staff the store screens pick from (requesting department, recipient, responsible person). */
@Service
public class StoreDirectoryService {
    private static final Set<Role> STAFF = EnumSet.of(Role.ADMIN, Role.MANAGER, Role.CASHIER, Role.RIDER, Role.HR, Role.CHEF, Role.STORE);

    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final StoreLookups lookups;

    public StoreDirectoryService(DepartmentRepository departmentRepository, UserRepository userRepository,
                                 EmployeeRepository employeeRepository, StoreLookups lookups) {
        this.departmentRepository = departmentRepository;
        this.userRepository = userRepository;
        this.employeeRepository = employeeRepository;
        this.lookups = lookups;
    }

    @Transactional(readOnly = true)
    public List<DepartmentOption> departments(StoreAccess access, UUID branchId) {
        Map<UUID, String> branches = lookups.branchNames();
        return departmentRepository.findAllByOrderByNameAsc().stream()
                .filter(DepartmentEntity::isActive)
                .filter(d -> d.getBranchId() == null || access.canSeeBranch(d.getBranchId()))
                .filter(d -> branchId == null || d.getBranchId() == null || branchId.equals(d.getBranchId()))
                .map(d -> new DepartmentOption(d.getId(), d.getCode(), d.getName(), d.getBranchId(), branches.get(d.getBranchId())))
                .toList();
    }

    /** Active staff in the user's branches, optionally only one department's. */
    @Transactional(readOnly = true)
    public List<StaffOption> staff(StoreAccess access, UUID branchId, UUID departmentId, String q) {
        List<UserEntity> users = userRepository.findByRoleInAndActiveTrueOrderByNameAsc(STAFF).stream()
                .filter(u -> {
                    UUID b = u.getBranch() == null ? null : u.getBranch().getId();
                    return b == null || access.canSeeBranch(b);
                })
                .filter(u -> branchId == null || u.getBranch() == null || branchId.equals(u.getBranch().getId()))
                .toList();
        Map<UUID, EmployeeEntity> employees = users.isEmpty() ? Map.of()
                : employeeRepository.findByUserIdIn(users.stream().map(UserEntity::getId).toList()).stream()
                .collect(Collectors.toMap(EmployeeEntity::getUserId, Function.identity(), (a, b) -> a));
        String needle = q == null ? null : q.trim().toLowerCase();
        return users.stream().map(u -> {
                    EmployeeEntity e = employees.get(u.getId());
                    DepartmentEntity d = e == null ? null : e.getDepartment();
                    return new StaffOption(u.getId(), u.getName(), u.getRole().name(),
                            u.getBranch() == null ? null : u.getBranch().getId(), e == null ? null : e.getEmployeeNumber(),
                            d == null ? null : d.getId(), d == null ? null : d.getName(), u.getPinHash() != null);
                })
                .filter(s -> departmentId == null || departmentId.equals(s.departmentId()))
                .filter(s -> needle == null || needle.isEmpty() || Texts.containsIgnoreCase(s.name(), needle)
                        || Texts.containsIgnoreCase(s.staffNumber(), needle))
                .toList();
    }

    public record DepartmentOption(UUID id, String code, String name, UUID branchId, String branchName) {}

    public record StaffOption(UUID id, String name, String role, UUID branchId, String staffNumber, UUID departmentId,
                              String departmentName, boolean hasPin) {}
}
