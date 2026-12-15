package com.restaurantmanager.core.store.common;

/**
 * Who decides on a submitted requisition (Settings > Store). The mode in force at submission is stored on the
 * requisition, so changing the setting never moves requisitions already in progress.
 *
 * <ul>
 *   <li>MANAGER: a manager or administrator (holding store.requisition.approve) approves or rejects; the store can only
 *   issue what they approved.</li>
 *   <li>STORE: a store officer holding store.requisition.approve reviews it and may approve all, part or none, but never
 *   more than the store holds.</li>
 *   <li>NONE: no separate approval; the requisition goes straight to the store, which issues what it has.</li>
 * </ul>
 */
public enum ApprovalMode {
    MANAGER, STORE, NONE;

    public String label() {
        return switch (this) {
            case MANAGER -> "Manager or admin approval";
            case STORE -> "Store review";
            case NONE -> "No additional approval";
        };
    }
}
