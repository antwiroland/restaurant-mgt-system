package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Kitchen stock behaviour (store rules are in store_settings). */
@Entity
@Table(name = "settings_inventory")
public class InventorySettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "block_when_insufficient")
    private boolean blockWhenInsufficient = true;

    public Integer getId() { return id; }
    public boolean isBlockWhenInsufficient() { return blockWhenInsufficient; }
    public void setBlockWhenInsufficient(boolean blockWhenInsufficient) { this.blockWhenInsufficient = blockWhenInsufficient; }
}
