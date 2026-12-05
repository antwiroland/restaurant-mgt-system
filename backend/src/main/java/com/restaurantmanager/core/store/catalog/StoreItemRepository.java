package com.restaurantmanager.core.store.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StoreItemRepository extends JpaRepository<StoreItemEntity, UUID> {
    List<StoreItemEntity> findAllByOrderByNameAsc();

    Optional<StoreItemEntity> findByIngredientId(UUID ingredientId);

    List<StoreItemEntity> findByIngredientIdIsNotNull();

    boolean existsBySkuIgnoreCase(String sku);

    boolean existsBySkuIgnoreCaseAndIdNot(String sku, UUID id);

    boolean existsByBarcode(String barcode);

    boolean existsByBarcodeAndIdNot(String barcode, UUID id);

    Optional<StoreItemEntity> findByBarcode(String barcode);

    boolean existsByCategory_IdOrSubcategory_Id(UUID categoryId, UUID subcategoryId);
}
