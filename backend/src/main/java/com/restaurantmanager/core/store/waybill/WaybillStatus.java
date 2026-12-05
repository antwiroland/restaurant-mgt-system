package com.restaurantmanager.core.store.waybill;

/** A waybill is issued (stock has left the store) and waits for the recipient's signature; once signed it never changes. */
public enum WaybillStatus { PENDING_ACKNOWLEDGEMENT, ACKNOWLEDGED, REVERSED }
