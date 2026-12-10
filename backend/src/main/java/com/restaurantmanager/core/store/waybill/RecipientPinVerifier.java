package com.restaurantmanager.core.store.waybill;

import com.restaurantmanager.core.audit.AuditService;
import com.restaurantmanager.core.common.ApiException;
import com.restaurantmanager.core.common.AuditAction;
import com.restaurantmanager.core.config.SecurityProps;
import com.restaurantmanager.core.user.UserEntity;
import com.restaurantmanager.core.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Checks a recipient's own staff PIN when they sign a waybill on the storekeeper's terminal, so a storekeeper cannot
 * sign on someone else's behalf. Failed attempts count towards the same lock-out as every other PIN check, and are
 * kept even though the acknowledgement itself is refused.
 */
@Service
public class RecipientPinVerifier {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityProps securityProps;
    private final AuditService auditService;

    public RecipientPinVerifier(UserRepository userRepository, PasswordEncoder passwordEncoder, SecurityProps securityProps,
                                AuditService auditService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityProps = securityProps;
        this.auditService = auditService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = ApiException.class)
    public void verify(UUID userId, String pin) {
        UserEntity user = userRepository.findById(userId).orElseThrow(() -> new ApiException(404, "Recipient not found"));
        if (user.getPinHash() == null) {
            throw new ApiException(400, user.getName() + " has no PIN set: they must sign in and acknowledge the waybill on their own account");
        }
        if (user.getPinLockedUntil() != null && user.getPinLockedUntil().isAfter(Instant.now())) {
            throw new ApiException(423, user.getName() + "'s PIN is locked after too many wrong attempts. Try again later");
        }
        if (pin == null || pin.isBlank() || !passwordEncoder.matches(pin, user.getPinHash())) {
            short failures = (short) (user.getPinFailCount() + 1);
            user.setPinFailCount(failures);
            auditService.log(user, AuditAction.PIN_FAILED, "User", user.getId(), "{\"context\":\"waybill acknowledgement\",\"attempt\":" + failures + "}", null);
            if (failures >= securityProps.getPin().getMaxFailedAttempts()) {
                user.setPinLockedUntil(Instant.now().plusSeconds(securityProps.getPin().getLockoutMinutes() * 60L));
                user.setPinFailCount((short) 0);
                auditService.log(user, AuditAction.PIN_LOCKED, "User", user.getId(), "{\"context\":\"waybill acknowledgement\"}", null);
            }
            userRepository.save(user);
            throw new ApiException(401, "That PIN is not correct for " + user.getName());
        }
        user.setPinFailCount((short) 0);
        user.setPinLockedUntil(null);
        userRepository.save(user);
    }
}
