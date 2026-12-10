package com.restaurantmanager.core.reservation.deposit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReservationPaymentSettingsRepository extends JpaRepository<ReservationPaymentSettingsEntity, UUID> {
    Optional<ReservationPaymentSettingsEntity> findByBranchId(UUID branchId);

    Optional<ReservationPaymentSettingsEntity> findFirstByBranchIdIsNull();
}
