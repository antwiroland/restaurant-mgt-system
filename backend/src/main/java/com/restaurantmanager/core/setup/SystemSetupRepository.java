package com.restaurantmanager.core.setup;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SystemSetupRepository extends JpaRepository<SystemSetupEntity, Integer> {
    /** Row lock: concurrent setup requests queue here, so only the first can create an administrator. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SystemSetupEntity s where s.id = :id")
    Optional<SystemSetupEntity> lockById(@Param("id") Integer id);
}
