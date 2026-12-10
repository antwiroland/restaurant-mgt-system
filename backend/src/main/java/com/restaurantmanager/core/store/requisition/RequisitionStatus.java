package com.restaurantmanager.core.store.requisition;

import java.util.EnumSet;
import java.util.Set;

/**
 * DRAFT -> SUBMITTED (awaiting the department manager's endorsement, when the store setting asks for it) ->
 * PENDING_APPROVAL -> APPROVED -> PARTIALLY_ISSUED -> ISSUED; or REJECTED / CANCELLED. Stock moves only when the
 * storekeeper issues, never on creation or approval.
 */
public enum RequisitionStatus {
    DRAFT, SUBMITTED, PENDING_APPROVAL, APPROVED, PARTIALLY_ISSUED, ISSUED, REJECTED, CANCELLED;

    /** Still in progress: blocks closing the store. */
    public static final Set<RequisitionStatus> OPEN = EnumSet.of(DRAFT, SUBMITTED, PENDING_APPROVAL, APPROVED, PARTIALLY_ISSUED);

    /** What the storekeeper can issue against. */
    public static final Set<RequisitionStatus> ISSUABLE = EnumSet.of(APPROVED, PARTIALLY_ISSUED);
}
