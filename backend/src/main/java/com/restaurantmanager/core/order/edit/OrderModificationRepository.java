package com.restaurantmanager.core.order.edit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrderModificationRepository extends JpaRepository<OrderModificationEntity, UUID> {
    List<OrderModificationEntity> findByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
