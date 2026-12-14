package com.restaurantmanager.core.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Which emails the application sends (the SMTP transport is in settings_mail). */
@Entity
@Table(name = "settings_email")
public class EmailSettingsEntity extends SettingsRow {
    public static final int SINGLETON_ID = 1;

    @Id
    private Integer id = SINGLETON_ID;

    @Column(name = "enabled")
    private boolean enabled = true;

    @Column(name = "staff_copy_address")
    private String staffCopyAddress;

    public Integer getId() { return id; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getStaffCopyAddress() { return staffCopyAddress; }
    public void setStaffCopyAddress(String staffCopyAddress) { this.staffCopyAddress = staffCopyAddress; }
}
