package com.restaurantmanager.core.store.returns;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockReturnRepository extends JpaRepository<StockReturnEntity, UUID> {
    Optional<StockReturnEntity> findByRequestKey(String requestKey);

    List<StockReturnEntity> findAllByOrderByReceivedAtDesc();
}
