package com.restaurantmanager.core.store.location;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface StoreRepository extends JpaRepository<StoreEntity, UUID> {
    List<StoreEntity> findAllByOrderByNameAsc();

    boolean existsByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, UUID id);

    @Query("select s.id from StoreEntity s where s.keeperUserId = :userId or s.managerUserId = :userId")
    List<UUID> assignedTo(UUID userId);
}
