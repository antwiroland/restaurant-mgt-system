package com.restaurantmanager.core.user;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.branch.BranchService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.common.Role;
import com.restaurantmanager.core.security.UserPrincipal;
import com.restaurantmanager.core.user.dto.AssignRoleRequest;
import com.restaurantmanager.core.user.dto.CustomerAddressRequest;
import com.restaurantmanager.core.user.dto.CustomerAddressResponse;
import com.restaurantmanager.core.user.dto.CustomerProfileUpdateRequest;
import com.restaurantmanager.core.user.dto.SetPinRequest;
import com.restaurantmanager.core.user.dto.UserResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final BranchService branchService;
    private final CustomerDeliveryAddressRepository customerDeliveryAddressRepository;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuditService auditService,
                       BranchService branchService,
                       CustomerDeliveryAddressRepository customerDeliveryAddressRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.branchService = branchService;
        this.customerDeliveryAddressRepository = customerDeliveryAddressRepository;
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listAll() {
        return userRepository.findAll().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public UserResponse assignRole(UserPrincipal principal, UUID userId, AssignRoleRequest request, String ipAddress) {
        if (principal.role() != Role.ADMIN) {
            throw new ApiException(403, "Only admin can assign roles");
        }
        UserEntity target = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(404, "User not found"));
        target.setRole(request.role());
        if (request.branchId() != null) {
            target.setBranch(branchService.require(request.branchId()));
        } else if (request.role() == Role.CUSTOMER || request.role() == Role.HR) {
            // an HR login without a branch is central HR (every branch)
            target.setBranch(null);
        }
        userRepository.save(target);

        UserEntity actor = userRepository.findById(principal.userId()).orElse(null);
        auditService.log(actor, AuditAction.ROLE_ASSIGNED, "User", target.getId(),
                "{\"newRole\":\"" + request.role().name() + "\"}", ipAddress);
        return toResponse(target);
    }

    @Transactional
    public void setPin(UserPrincipal principal, UUID userId, SetPinRequest request) {
        UserEntity target = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(404, "User not found"));
        if (target.getRole() != Role.MANAGER) {
            throw new ApiException(403, "PIN can only be set for manager accounts");
        }
        if (principal.role() == Role.MANAGER && !principal.userId().equals(userId)) {
            throw new ApiException(403, "Manager can only set own PIN");
        }
        if (principal.role() != Role.MANAGER && principal.role() != Role.ADMIN) {
            throw new ApiException(403, "Role cannot set PIN");
        }

        target.setPinHash(passwordEncoder.encode(request.pin()));
        target.setPinFailCount((short) 0);
        target.setPinLockedUntil(null);
        userRepository.save(target);
    }

    @Transactional(readOnly = true)
    public UserResponse me(UserPrincipal principal) {
        return toResponse(requireUser(principal.userId()));
    }

    @Transactional
    public UserResponse updateMe(UserPrincipal principal, CustomerProfileUpdateRequest request) {
        UserEntity user = requireUser(principal.userId());
        String phone = com.restaurantmanager.core.common.PhoneNormalizer.canonical(request.phone());
        boolean phoneChanged = !com.restaurantmanager.core.common.PhoneNormalizer.canonical(user.getPhone()).equals(phone);
        if (phoneChanged && userRepository.existsByPhoneAnyFormat(phone)) {
            throw new ApiException(409, "Phone already exists");
        }
        if (phoneChanged) {
            // A new number has not been proven yet: stop it from claiming guest records until it is verified.
            user.setPhoneVerifiedAt(null);
        }
        String email = request.email() == null || request.email().isBlank() ? null : request.email().trim();
        if (email != null && userRepository.existsByEmail(email)
                && (user.getEmail() == null || !user.getEmail().equalsIgnoreCase(email))) {
            throw new ApiException(409, "Email already exists");
        }
        user.setName(request.name().trim());
        user.setPhone(phone);
        user.setEmail(email);
        return toResponse(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public List<CustomerAddressResponse> myAddresses(UserPrincipal principal) {
        return customerDeliveryAddressRepository.findByUser_IdOrderByDefaultAddressDescCreatedAtAsc(principal.userId()).stream()
                .map(this::toAddressResponse)
                .toList();
    }

    @Transactional
    public CustomerAddressResponse addAddress(UserPrincipal principal, CustomerAddressRequest request) {
        UserEntity user = requireUser(principal.userId());
        if (request.isDefault()) {
            customerDeliveryAddressRepository.clearDefaultForUser(user.getId());
        }
        CustomerDeliveryAddressEntity address = new CustomerDeliveryAddressEntity();
        address.setUser(user);
        address.setLabel(request.label().trim());
        address.setAddressLine(request.addressLine().trim());
        address.setCity(blankToNull(request.city()));
        address.setLandmark(blankToNull(request.landmark()));
        address.setDefaultAddress(request.isDefault());
        return toAddressResponse(customerDeliveryAddressRepository.save(address));
    }

    private UserEntity requireUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(404, "User not found"));
    }

    private CustomerAddressResponse toAddressResponse(CustomerDeliveryAddressEntity address) {
        return new CustomerAddressResponse(
                address.getId(),
                address.getLabel(),
                address.getAddressLine(),
                address.getCity(),
                address.getLandmark(),
                address.isDefaultAddress());
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private UserResponse toResponse(UserEntity user) {
        return new UserResponse(
                user.getId(),
                user.getName(),
                user.getPhone(),
                user.getEmail(),
                user.getRole(),
                user.isActive(),
                user.getBranch() == null ? null : user.getBranch().getId(),
                user.getBranch() == null ? null : user.getBranch().getName());
    }
}
