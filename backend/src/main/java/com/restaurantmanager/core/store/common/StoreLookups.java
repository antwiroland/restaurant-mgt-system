package com.restaurantmanager.core.store.common;

import com.restaurantmanager.core.branch.BranchEntity;
import com.restaurantmanager.core.branch.BranchRepository;
import com.restaurantmanager.core.hr.employee.EmployeeEntity;
import com.restaurantmanager.core.hr.employee.EmployeeRepository;
import com.restaurantmanager.core.hr.org.DepartmentEntity;
import com.restaurantmanager.core.hr.org.DepartmentRepository;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/** Names for ids shown on store screens and documents (branches, departments, people). */
@Component
public class StoreLookups {
    private final BranchRepository branchRepository;
    private final DepartmentRepository departmentRepository;
    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;

    public StoreLookups(BranchRepository branchRepository, DepartmentRepository departmentRepository,
                        UserRepository userRepository, EmployeeRepository employeeRepository) {
        this.branchRepository = branchRepository;
        this.departmentRepository = departmentRepository;
        this.userRepository = userRepository;
        this.employeeRepository = employeeRepository;
    }

    public Map<UUID, String> branchNames() {
        return branchRepository.findAll().stream().collect(Collectors.toMap(BranchEntity::getId, BranchEntity::getName));
    }

    public boolean anyBranches() {
        return branchRepository.count() > 0;
    }

    public Map<UUID, String> departmentNames() {
        return departmentRepository.findAll().stream().collect(Collectors.toMap(DepartmentEntity::getId, DepartmentEntity::getName));
    }

    public Map<UUID, String> userNames(Collection<UUID> ids) {
        var wanted = ids.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllById(wanted).stream().collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
    }

    /** Staff (employee) numbers of users with an employee record. */
    public Map<UUID, String> staffNumbers(Collection<UUID> userIds) {
        var wanted = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> numbers = new HashMap<>();
        for (EmployeeEntity e : employeeRepository.findByUserIdIn(wanted)) {
            numbers.put(e.getUserId(), e.getEmployeeNumber());
        }
        return numbers;
    }

    public String staffNumber(UUID userId) {
        return userId == null ? null : employeeRepository.findByUserId(userId).map(EmployeeEntity::getEmployeeNumber).orElse(null);
    }
}
