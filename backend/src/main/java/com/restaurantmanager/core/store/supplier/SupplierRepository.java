package com.restaurantmanager.core.store.supplier;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupplierRepository extends JpaRepository<SupplierEntity, UUID> {
    Optional<SupplierEntity> findByNameIgnoreCase(String name);

    List<SupplierEntity> findAllByOrderByNameAsc();
}
