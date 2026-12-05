package com.restaurantmanager.core.store.returns;

/** CANCELLED: the waybill that created it was reversed before it was signed. */
public enum ObligationStatus { OUTSTANDING, PARTIALLY_RETURNED, FULLY_RETURNED, CLOSED_WITH_WRITE_OFF, CANCELLED }
