package com.restaurantmanager.core.reservation.deposit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DepositApplicationRepository extends JpaRepository<DepositApplicationEntity, UUID> {
    Optional<DepositApplicationEntity> findByReservationId(UUID reservationId);

    List<DepositApplicationEntity> findByOrderId(UUID orderId);
}
