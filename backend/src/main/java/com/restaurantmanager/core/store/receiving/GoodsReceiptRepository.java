package com.restaurantmanager.core.store.receiving;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GoodsReceiptRepository extends JpaRepository<GoodsReceiptEntity, UUID> {
    Optional<GoodsReceiptEntity> findByRequestKey(String requestKey);

    List<GoodsReceiptEntity> findAllByOrderByReceivedAtDesc();

    List<GoodsReceiptEntity> findBySupplierIdAndInvoiceNoIgnoreCaseAndStatusNot(UUID supplierId, String invoiceNo, ReceiptStatus status);

    List<GoodsReceiptEntity> findBySupplierIdOrderByReceivedAtDesc(UUID supplierId);
}
