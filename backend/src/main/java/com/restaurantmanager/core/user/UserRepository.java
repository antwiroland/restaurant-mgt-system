package com.restaurantmanager.core.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    boolean existsByPhone(String phone);

    boolean existsByEmail(String email);

    Optional<UserEntity> findByPhone(String phone);

    Optional<UserEntity> findByEmailIgnoreCase(String email);

    /** Looks a phone up in E.164 first, then exactly as typed (accounts the V33 backfill could not rewrite). */
    default Optional<UserEntity> findByPhoneAnyFormat(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String trimmed = raw.trim();
        Optional<String> e164 = com.restaurantmanager.core.common.PhoneNormalizer.tryNormalize(trimmed);
        if (e164.isPresent()) {
            Optional<UserEntity> found = findByPhone(e164.get());
            if (found.isPresent() || e164.get().equals(trimmed)) {
                return found;
            }
        }
        return findByPhone(trimmed);
    }

    default boolean existsByPhoneAnyFormat(String raw) {
        return findByPhoneAnyFormat(raw).isPresent();
    }

    boolean existsByRoleAndActiveTrue(com.restaurantmanager.core.common.Role role);

    java.util.List<UserEntity> findByRoleAndActiveTrueOrderByNameAsc(com.restaurantmanager.core.common.Role role);

    java.util.List<UserEntity> findByRoleInAndActiveTrueOrderByNameAsc(java.util.Collection<com.restaurantmanager.core.common.Role> roles);
}
