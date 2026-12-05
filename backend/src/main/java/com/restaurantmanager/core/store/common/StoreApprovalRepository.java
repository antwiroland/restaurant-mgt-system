package com.restaurantmanager.core.store.common;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StoreApprovalRepository extends JpaRepository<StoreApprovalEntity, UUID> {
    List<StoreApprovalEntity> findByDocumentTypeAndDocumentIdOrderByCreatedAtAsc(String documentType, UUID documentId);
}
