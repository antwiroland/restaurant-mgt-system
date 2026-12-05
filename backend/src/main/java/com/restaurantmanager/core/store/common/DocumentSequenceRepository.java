package com.restaurantmanager.core.store.common;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface DocumentSequenceRepository extends JpaRepository<DocumentSequenceEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DocumentSequenceEntity s where s.docType = :docType")
    Optional<DocumentSequenceEntity> lock(String docType);
}
