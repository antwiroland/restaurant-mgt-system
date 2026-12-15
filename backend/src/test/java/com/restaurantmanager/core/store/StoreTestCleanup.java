package com.restaurantmanager.core.store;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes store rows between integration tests, in foreign-key order. On PostgreSQL the stock ledger is append-only, so
 * the purge switch the migration provides is turned on for this transaction only.
 */
@Component
public class StoreTestCleanup {
    private static final String[] TRANSACTIONAL_TABLES = {
            "store_documents", "store_write_offs", "store_return_items", "store_returns", "store_return_obligations",
            "store_goods_receipt_items", "store_goods_receipts", "store_suppliers",
            "store_waybill_signatures", "store_waybill_items", "store_waybills", "store_approvals",
            "store_requisition_items", "store_requisitions", "store_stock_movements", "store_balances",
            "store_item_units", "store_items", "store_departments", "stores", "store_user_permissions"};

    private final EntityManager entityManager;

    public StoreTestCleanup(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Full clean for H2 tests, where nothing is seeded. */
    @Transactional
    public void clean() {
        cleanTransactions();
        entityManager.createNativeQuery("delete from store_settings").executeUpdate();
        entityManager.createNativeQuery("delete from store_categories where parent_id is not null").executeUpdate();
        entityManager.createNativeQuery("delete from store_categories").executeUpdate();
        entityManager.createNativeQuery("delete from store_units").executeUpdate();
    }

    /** Keeps migration-seeded units, categories, settings and document counters. */
    @Transactional
    public void cleanTransactions() {
        String product = entityManager.unwrap(Session.class).doReturningWork(c -> c.getMetaData().getDatabaseProductName());
        if (product.toLowerCase().contains("postgres")) {
            entityManager.createNativeQuery("select set_config('store.allow_ledger_purge', 'on', true)").getSingleResult();
        }
        for (String table : TRANSACTIONAL_TABLES) {
            entityManager.createNativeQuery("delete from " + table).executeUpdate();
        }
    }
}
