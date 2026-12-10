package com.restaurantmanager.core.cart;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;

public interface CustomerCartRepository extends JpaRepository<CustomerCartEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CustomerCartEntity c where c.userId = :userId")
    Optional<CustomerCartEntity> lockByUserId(@Param("userId") UUID userId);
}
