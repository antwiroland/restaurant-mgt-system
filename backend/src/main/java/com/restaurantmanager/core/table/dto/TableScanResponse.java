package com.restaurantmanager.core.table.dto;

import com.restaurantmanager.core.table.TableStatus;

import java.util.UUID;

public record TableScanResponse(
        UUID tableId,
        String tableNumber,
        TableStatus status,
        /** A party's orders are open at the table: the guest must enter the phone number on them before seeing anything. */
        boolean requiresVerification
) {
    public TableScanResponse(UUID tableId, String tableNumber, TableStatus status) {
        this(tableId, tableNumber, status, false);
    }
}
