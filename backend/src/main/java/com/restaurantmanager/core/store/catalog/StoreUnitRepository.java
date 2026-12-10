package com.restaurantmanager.core.store.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StoreUnitRepository extends JpaRepository<StoreUnitEntity, UUID> {
    List<StoreUnitEntity> findAllByOrderByNameAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);
}
