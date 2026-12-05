package com.restaurantmanager.core.store.returns;

/** GOOD goes back to available stock; anything else goes to quarantine until a manager reviews it. */
public enum ItemCondition {
    GOOD, DAMAGED, INCOMPLETE, UNUSABLE;

    public boolean usable() {
        return this == GOOD;
    }
}
