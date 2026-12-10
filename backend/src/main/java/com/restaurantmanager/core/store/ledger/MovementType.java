package com.restaurantmanager.core.store.ledger;

public enum MovementType {
    OPENING_BALANCE,
    GOODS_RECEIVED,
    STOCK_ISSUED,
    STOCK_RETURNED,
    STOCK_TRANSFER_OUT,
    STOCK_TRANSFER_IN,
    POS_CONSUMPTION,
    WASTAGE,
    STOCK_ADJUSTMENT,
    SUPPLIER_RETURN,
    WRITE_OFF,
    /** Reviewed damaged stock moved from quarantine back to available. */
    QUARANTINE_RELEASE,
    /** An unacknowledged waybill was reversed: the stock goes back where it came from. */
    ISSUE_REVERSAL
}
