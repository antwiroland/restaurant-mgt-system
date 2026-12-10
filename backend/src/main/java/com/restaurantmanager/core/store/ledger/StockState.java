package com.restaurantmanager.core.store.ledger;

/**
 * Where a quantity sits. AVAILABLE can be issued; QUARANTINE is damaged or doubtful stock waiting for review and is
 * never issued; ON_LOAN is returnable stock issued out and not yet back (or written off).
 */
public enum StockState { AVAILABLE, QUARANTINE, ON_LOAN }
